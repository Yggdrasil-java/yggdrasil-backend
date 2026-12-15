package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.api.dto.PreGoLiveDiffResponse;
import dev.yggdrasil.backend.domain.AccessDeniedException;
import dev.yggdrasil.backend.domain.ChampionPromotedEvent;
import dev.yggdrasil.backend.domain.DomainEventPublisher;
import dev.yggdrasil.backend.domain.GovernanceAuditEntry;
import dev.yggdrasil.backend.domain.ModelRevisionStore;
import dev.yggdrasil.backend.domain.PromotionRequest;
import dev.yggdrasil.backend.domain.PromotionRequestStatus;
import dev.yggdrasil.backend.domain.PromotionRequestStore;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.core.governance.ModelRevisionDiffer;
import dev.yggdrasil.core.governance.PromotionResult;
import dev.yggdrasil.core.governance.RevisionDiffReport;
import dev.yggdrasil.core.governance.RevisionGovernanceException;
import dev.yggdrasil.core.governance.RevisionManager;
import dev.yggdrasil.core.model.Mandator;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.validation.ModelRevisionValidator;
import dev.yggdrasil.core.validation.ValidationResult;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ModelRevisionService {

    private final ModelRevisionStore repository;
    private final PromotionRequestStore promotionRequestStore;
    private final MandatorService mandatorService;
    private final RevisionManager revisionManager;
    private final ModelRevisionValidator validator;
    private final ModelRevisionDiffer revisionDiffer;
    private final DomainEventPublisher eventPublisher;

    public ModelRevisionService(
        ModelRevisionStore repository,
        PromotionRequestStore promotionRequestStore,
        MandatorService mandatorService,
        RevisionManager revisionManager,
        ModelRevisionValidator validator,
        ModelRevisionDiffer revisionDiffer,
        DomainEventPublisher eventPublisher
    ) {
        this.repository = repository;
        this.promotionRequestStore = promotionRequestStore;
        this.mandatorService = mandatorService;
        this.revisionManager = revisionManager;
        this.validator = validator;
        this.revisionDiffer = revisionDiffer;
        this.eventPublisher = eventPublisher;
    }

    public List<ModelRevision> listByMandator(String mandatorId, String modelKey) {
        mandatorService.requireExists(mandatorId);
        if (modelKey != null && !modelKey.isBlank()) {
            return repository.findByMandatorAndKey(mandatorId, modelKey);
        }
        return repository.findByMandator(mandatorId);
    }

    public ModelRevision getById(String mandatorId, String revisionId) {
        ModelRevision revision = repository.findById(revisionId)
            .orElseThrow(() -> new ResourceNotFoundException("ModelRevision not found: " + revisionId));
        if (!revision.mandatorId().equals(mandatorId)) {
            throw new ResourceNotFoundException("ModelRevision '" + revisionId + "' not found under mandator: " + mandatorId);
        }
        return revision;
    }

    public ModelRevision getChampion(String mandatorId, String modelKey) {
        return repository.findChampion(mandatorId, modelKey)
            .orElseThrow(() -> new ResourceNotFoundException(
                "No active CHAMPION found for mandator '" + mandatorId + "' and modelKey '" + modelKey + "'"
            ));
    }

    public ModelRevision createChallenger(String mandatorId, ModelRevision draft) {
        mandatorService.requireExists(mandatorId);
        if (draft == null || draft.key() == null || draft.key().isBlank()) {
            throw new IllegalArgumentException("ModelRevision key must not be blank");
        }

        int nextVersion = repository.nextVersion(mandatorId, draft.key());
        String requestedId = (draft.id() != null && !draft.id().isBlank()) ? draft.id().trim() : null;
        String revisionId = (requestedId != null && repository.findById(requestedId).isEmpty())
            ? requestedId
            : draft.key() + "-v" + nextVersion + "-" + shortUuid();

        ModelRevision challenger = new ModelRevision(
            revisionId,
            mandatorId,
            draft.key(),
            draft.name(),
            draft.description(),
            nextVersion,
            RevisionStatus.CHALLENGER,
            draft.executionStrategy(),
            draft.attributes(),
            draft.decisions(),
            draft.defaultDecision(),
            draft.counters(),
            draft.precedents(),
            draft.rules(),
            draft.finalRules(),
            draft.defaultOutput()
        );

        repository.insert(challenger);
        repository.recordGovernanceAudit(mandatorId, "CREATE_CHALLENGER", challenger.id(), null, "Created version " + nextVersion);
        return challenger;
    }

    public ModelRevision updateChallenger(String mandatorId, String revisionId, ModelRevision updatedPayload) {
        ModelRevision existing = getById(mandatorId, revisionId);
        revisionManager.assertEditable(existing);

        ModelRevision updated = new ModelRevision(
            existing.id(),
            existing.mandatorId(),
            existing.key(),
            updatedPayload.name(),
            updatedPayload.description(),
            existing.version(),
            RevisionStatus.CHALLENGER,
            updatedPayload.executionStrategy(),
            updatedPayload.attributes(),
            updatedPayload.decisions(),
            updatedPayload.defaultDecision(),
            updatedPayload.counters(),
            updatedPayload.precedents(),
            updatedPayload.rules(),
            updatedPayload.finalRules(),
            updatedPayload.defaultOutput()
        );

        repository.update(updated);
        return updated;
    }

    public ModelRevision cloneToChallenger(String mandatorId, String sourceRevisionId) {
        ModelRevision source = getById(mandatorId, sourceRevisionId);
        int nextVersion = repository.nextVersion(mandatorId, source.key());
        String newId = source.key() + "-v" + nextVersion + "-" + shortUuid();

        ModelRevision challenger = revisionManager.createChallengerFrom(source, newId, nextVersion);
        repository.insert(challenger);
        repository.recordGovernanceAudit(
            mandatorId,
            "CLONE_TO_CHALLENGER",
            challenger.id(),
            source.id(),
            "Cloned from revision " + source.id() + " (v" + source.version() + ")"
        );
        return challenger;
    }

    public ValidationResult validate(String mandatorId, String revisionId) {
        ModelRevision revision = getById(mandatorId, revisionId);
        return validator.validate(revision);
    }

    public ValidationResult validateDraft(ModelRevision draft) {
        return validator.validate(draft);
    }

    public RevisionDiffReport compareRevisions(String mandatorId, String baseRevisionId, String targetRevisionId) {
        ModelRevision base = getById(mandatorId, baseRevisionId);
        ModelRevision target = getById(mandatorId, targetRevisionId);
        return revisionDiffer.diff(base, target);
    }

    public PreGoLiveDiffResponse preGoLiveDiff(String mandatorId, String challengerRevisionId) {
        ModelRevision challenger = getById(mandatorId, challengerRevisionId);
        ModelRevision currentChampion = repository.findChampion(mandatorId, challenger.key()).orElse(null);

        RevisionDiffReport diffReport = revisionDiffer.diff(currentChampion, challenger);
        ValidationResult validationResult = validator.validate(challenger);

        List<String> otherOpenChallengers = repository.findByMandatorAndKey(mandatorId, challenger.key()).stream()
            .filter(rev -> rev.status() == RevisionStatus.CHALLENGER && !rev.id().equals(challenger.id()))
            .map(ModelRevision::id)
            .toList();

        List<String> warnings = new ArrayList<>();
        if (diffReport.initialDeployment()) {
            warnings.add("Primeira promocao deste modelo (nenhum Champion ativo anterior).");
        }
        if (!diffReport.impactSummary().addedProfilingIndexes().isEmpty()) {
            warnings.add("Novos indices de profiling serao materializados no Go-Live: "
                + diffReport.impactSummary().addedProfilingIndexes());
        }
        if (!diffReport.impactSummary().addedReferenceLists().isEmpty()) {
            warnings.add("Certifique-se de que as listas Masterdata existem e estao populadas: "
                + diffReport.impactSummary().addedReferenceLists());
        }
        if (!otherOpenChallengers.isEmpty()) {
            warnings.add("Existem " + otherOpenChallengers.size()
                + " outro(s) Challenger(s) aberto(s) para '" + challenger.key()
                + "' que ficarao defasados apos o Go-Live.");
        }
        if (!diffReport.hasChanges() && !diffReport.initialDeployment()) {
            warnings.add("Nenhuma diferenca estrutural encontrada em relacao ao Champion atual.");
        }

        boolean readyForGoLive = validationResult.isValid()
            && (challenger.status() == RevisionStatus.CHALLENGER || challenger.status() == RevisionStatus.PENDING_APPROVAL);
        return new PreGoLiveDiffResponse(
            diffReport,
            validationResult,
            readyForGoLive,
            otherOpenChallengers,
            warnings
        );
    }

    public PromotionResult promote(String mandatorId, String challengerRevisionId) {
        Mandator mandator = mandatorService.getById(mandatorId);
        if (mandator.dualControlEnabled()) {
            throw new RevisionGovernanceException(
                "Mandator '" + mandatorId + "' requires 4-eyes dual-control approval. "
                    + "Submit via request-promotion and have a different APPROVER call approve-promotion."
            );
        }
        ModelRevision challenger = getById(mandatorId, challengerRevisionId);
        return executePromotion(challenger, "PROMOTE_CHAMPION", "Promoted v" + challenger.version() + " to CHAMPION");
    }

    public PromotionRequest requestPromotion(String mandatorId, String revisionId, String comment, String requestedBy) {
        mandatorService.requireExists(mandatorId);
        ModelRevision challenger = getById(mandatorId, revisionId);
        ModelRevision pending = revisionManager.submitForApproval(challenger);
        repository.update(pending);

        String actor = (requestedBy == null || requestedBy.isBlank()) ? "system" : requestedBy.trim();
        PromotionRequest request = new PromotionRequest(
            UUID.randomUUID().toString(),
            mandatorId,
            pending.id(),
            pending.key(),
            PromotionRequestStatus.PENDING,
            actor,
            Instant.now(),
            comment,
            null,
            null,
            null
        );
        promotionRequestStore.insert(request);
        repository.recordGovernanceAudit(
            mandatorId,
            "PROMOTION_REQUESTED",
            pending.id(),
            null,
            "Requested by " + actor + (comment != null && !comment.isBlank() ? " — " + comment : "")
        );
        return request;
    }

    public PromotionResult approvePromotion(String mandatorId, String revisionId, String comment, String reviewer) {
        Mandator mandator = mandatorService.getById(mandatorId);
        ModelRevision pendingRevision = getById(mandatorId, revisionId);
        if (pendingRevision.status() != RevisionStatus.PENDING_APPROVAL) {
            throw new RevisionGovernanceException(
                "Revision '" + revisionId + "' is not in PENDING_APPROVAL status (current: " + pendingRevision.status() + ")"
            );
        }

        String actor = (reviewer == null || reviewer.isBlank()) ? "system" : reviewer.trim();
        PromotionRequest pendingRequest = promotionRequestStore.findPendingByRevision(mandatorId, revisionId)
            .orElseThrow(() -> new ResourceNotFoundException(
                "No pending promotion request found for revision: " + revisionId
            ));

        if (mandator.dualControlEnabled() && pendingRequest.requestedBy().equalsIgnoreCase(actor)) {
            throw new AccessDeniedException(
                "4-eyes dual-control violation: '" + actor
                    + "' requested this promotion and cannot self-approve it. A different APPROVER or ADMIN must approve."
            );
        }

        PromotionResult promotion = executePromotion(
            pendingRevision,
            "PROMOTION_APPROVED",
            "Approved by " + actor + " (requested by " + pendingRequest.requestedBy() + ")"
                + (comment != null && !comment.isBlank() ? " — " + comment : "")
        );

        PromotionRequest approved = new PromotionRequest(
            pendingRequest.id(),
            pendingRequest.mandatorId(),
            pendingRequest.revisionId(),
            pendingRequest.modelKey(),
            PromotionRequestStatus.APPROVED,
            pendingRequest.requestedBy(),
            pendingRequest.requestedAt(),
            pendingRequest.requestComment(),
            actor,
            Instant.now(),
            comment
        );
        promotionRequestStore.update(approved);
        return promotion;
    }

    public PromotionRequest rejectPromotion(String mandatorId, String revisionId, String comment, String reviewer) {
        mandatorService.requireExists(mandatorId);
        ModelRevision pendingRevision = getById(mandatorId, revisionId);
        ModelRevision returnedChallenger = revisionManager.rejectApproval(pendingRevision);
        repository.update(returnedChallenger);

        String actor = (reviewer == null || reviewer.isBlank()) ? "system" : reviewer.trim();
        PromotionRequest pendingRequest = promotionRequestStore.findPendingByRevision(mandatorId, revisionId)
            .orElseThrow(() -> new ResourceNotFoundException(
                "No pending promotion request found for revision: " + revisionId
            ));

        PromotionRequest rejected = new PromotionRequest(
            pendingRequest.id(),
            pendingRequest.mandatorId(),
            pendingRequest.revisionId(),
            pendingRequest.modelKey(),
            PromotionRequestStatus.REJECTED,
            pendingRequest.requestedBy(),
            pendingRequest.requestedAt(),
            pendingRequest.requestComment(),
            actor,
            Instant.now(),
            comment
        );
        promotionRequestStore.update(rejected);
        repository.recordGovernanceAudit(
            mandatorId,
            "PROMOTION_REJECTED",
            returnedChallenger.id(),
            null,
            "Rejected by " + actor + (comment != null && !comment.isBlank() ? " — " + comment : "")
        );
        return rejected;
    }

    public List<PromotionRequest> listPromotionRequests(String mandatorId, int limit) {
        mandatorService.requireExists(mandatorId);
        return promotionRequestStore.findByMandator(mandatorId, limit);
    }

    public PromotionResult rollbackToRevision(String mandatorId, String targetRevisionId) {
        ModelRevision target = getById(mandatorId, targetRevisionId);
        ModelRevision clonedChallenger = cloneToChallenger(mandatorId, target.id());
        return executePromotion(
            clonedChallenger,
            "ROLLBACK",
            "Rolled back to configuration from revision " + target.id() + " (v" + target.version() + ")"
        );
    }

    private PromotionResult executePromotion(ModelRevision candidate, String auditAction, String auditDetails) {
        ModelRevision currentChampion = repository.findChampion(candidate.mandatorId(), candidate.key()).orElse(null);
        PromotionResult promotion = revisionManager.promoteChallenger(candidate, currentChampion);

        if (promotion.archivedChampion() != null) {
            repository.update(promotion.archivedChampion());
        }
        repository.update(promotion.newChampion());
        repository.recordGovernanceAudit(
            candidate.mandatorId(),
            auditAction,
            promotion.newChampion().id(),
            promotion.archivedChampion() == null ? null : promotion.archivedChampion().id(),
            auditDetails
        );

        eventPublisher.publish(ChampionPromotedEvent.of(promotion.newChampion(), promotion.archivedChampion()));
        return promotion;
    }

    public List<GovernanceAuditEntry> governanceAudit(String mandatorId, int limit) {
        mandatorService.requireExists(mandatorId);
        return repository.findGovernanceAudit(mandatorId, limit);
    }

    private String shortUuid() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
