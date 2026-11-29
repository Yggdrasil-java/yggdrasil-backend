package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.PreGoLiveDiffResponse;
import dev.yggdrasil.backend.api.dto.PromotionDecisionRequest;
import dev.yggdrasil.backend.application.ModelRevisionService;
import dev.yggdrasil.backend.domain.GovernanceAuditEntry;
import dev.yggdrasil.backend.domain.PromotionRequest;
import dev.yggdrasil.backend.infrastructure.security.SecurityContextHolder;
import dev.yggdrasil.core.governance.PromotionResult;
import dev.yggdrasil.core.governance.RevisionDiffReport;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.validation.ValidationResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/revisions")
public class ModelRevisionController {

    private final ModelRevisionService revisionService;

    public ModelRevisionController(ModelRevisionService revisionService) {
        this.revisionService = revisionService;
    }

    @GetMapping
    public List<ModelRevision> listRevisions(
        @PathVariable String mandatorId,
        @RequestParam(required = false) String modelKey
    ) {
        return revisionService.listByMandator(mandatorId, modelKey);
    }

    @GetMapping("/{revisionId}")
    public ModelRevision findRevision(@PathVariable String mandatorId, @PathVariable String revisionId) {
        return revisionService.getById(mandatorId, revisionId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ModelRevision createChallenger(@PathVariable String mandatorId, @RequestBody ModelRevision draft) {
        return revisionService.createChallenger(mandatorId, draft);
    }

    @PutMapping("/{revisionId}")
    public ModelRevision updateChallenger(
        @PathVariable String mandatorId,
        @PathVariable String revisionId,
        @RequestBody ModelRevision payload
    ) {
        return revisionService.updateChallenger(mandatorId, revisionId, payload);
    }

    @PostMapping("/{revisionId}/clone")
    @ResponseStatus(HttpStatus.CREATED)
    public ModelRevision cloneChallenger(@PathVariable String mandatorId, @PathVariable String revisionId) {
        return revisionService.cloneToChallenger(mandatorId, revisionId);
    }

    @PostMapping("/{revisionId}/validate")
    public ValidationResult validateRevision(@PathVariable String mandatorId, @PathVariable String revisionId) {
        return revisionService.validate(mandatorId, revisionId);
    }

    @PostMapping("/validate-draft")
    public ValidationResult validateDraft(@RequestBody ModelRevision draft) {
        return revisionService.validateDraft(draft);
    }

    @GetMapping("/{baseRevisionId}/diff/{targetRevisionId}")
    public RevisionDiffReport compareRevisions(
        @PathVariable String mandatorId,
        @PathVariable String baseRevisionId,
        @PathVariable String targetRevisionId
    ) {
        return revisionService.compareRevisions(mandatorId, baseRevisionId, targetRevisionId);
    }

    @GetMapping("/{challengerRevisionId}/pre-golive-diff")
    public PreGoLiveDiffResponse preGoLiveDiff(
        @PathVariable String mandatorId,
        @PathVariable String challengerRevisionId
    ) {
        return revisionService.preGoLiveDiff(mandatorId, challengerRevisionId);
    }

    @PostMapping("/{revisionId}/promote")
    public PromotionResult promoteChampion(@PathVariable String mandatorId, @PathVariable String revisionId) {
        return revisionService.promote(mandatorId, revisionId);
    }

    @PostMapping("/{revisionId}/request-promotion")
    @ResponseStatus(HttpStatus.CREATED)
    public PromotionRequest requestPromotion(
        @PathVariable String mandatorId,
        @PathVariable String revisionId,
        @RequestBody(required = false) PromotionDecisionRequest request
    ) {
        String actor = SecurityContextHolder.currentOrDefault("system").username();
        String comment = request == null ? null : request.comment();
        return revisionService.requestPromotion(mandatorId, revisionId, comment, actor);
    }

    @PostMapping("/{revisionId}/approve-promotion")
    public PromotionResult approvePromotion(
        @PathVariable String mandatorId,
        @PathVariable String revisionId,
        @RequestBody(required = false) PromotionDecisionRequest request
    ) {
        String actor = SecurityContextHolder.currentOrDefault("system").username();
        String comment = request == null ? null : request.comment();
        return revisionService.approvePromotion(mandatorId, revisionId, comment, actor);
    }

    @PostMapping("/{revisionId}/reject-promotion")
    public PromotionRequest rejectPromotion(
        @PathVariable String mandatorId,
        @PathVariable String revisionId,
        @RequestBody(required = false) PromotionDecisionRequest request
    ) {
        String actor = SecurityContextHolder.currentOrDefault("system").username();
        String comment = request == null ? null : request.comment();
        return revisionService.rejectPromotion(mandatorId, revisionId, comment, actor);
    }

    @GetMapping("/promotion-requests")
    public List<PromotionRequest> listPromotionRequests(
        @PathVariable String mandatorId,
        @RequestParam(defaultValue = "50") int limit
    ) {
        return revisionService.listPromotionRequests(mandatorId, limit);
    }

    @PostMapping("/{revisionId}/rollback")
    public PromotionResult rollbackChampion(@PathVariable String mandatorId, @PathVariable String revisionId) {
        return revisionService.rollbackToRevision(mandatorId, revisionId);
    }

    @GetMapping("/governance-audit")
    public List<GovernanceAuditEntry> listGovernanceAudit(
        @PathVariable String mandatorId,
        @RequestParam(defaultValue = "50") int limit
    ) {
        return revisionService.governanceAudit(mandatorId, limit);
    }
}
