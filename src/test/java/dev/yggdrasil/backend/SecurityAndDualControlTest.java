package dev.yggdrasil.backend;

import dev.yggdrasil.backend.api.dto.CreatedApiKeyResponse;
import dev.yggdrasil.backend.application.ApiKeyService;
import dev.yggdrasil.backend.application.MandatorService;
import dev.yggdrasil.backend.application.ModelRevisionService;
import dev.yggdrasil.backend.domain.AccessDeniedException;
import dev.yggdrasil.backend.domain.PromotionRequest;
import dev.yggdrasil.backend.domain.PromotionRequestStatus;
import dev.yggdrasil.core.governance.PromotionResult;
import dev.yggdrasil.core.governance.RevisionGovernanceException;
import dev.yggdrasil.core.model.ConditionLeaf;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.Mandator;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.model.Rule;
import dev.yggdrasil.core.model.operator.ComparisonOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class SecurityAndDualControlTest {

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void configureTempSqlite(DynamicPropertyRegistry registry) {
        registry.add("yggdrasil.storage.database", () -> "SQLITE");
        registry.add("yggdrasil.storage.cache", () -> "MEMORY");
        registry.add("yggdrasil.database.sqlite.path", () -> tempDir.resolve("yggdrasil-sec-it.db").toString());
    }

    @Autowired
    private MandatorService mandatorService;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ModelRevisionService revisionService;

    @Test
    void managesMandatorScopedApiKeysWithHashingAndRevocation() {
        String mandatorId = "sec-bank";
        mandatorService.save(new Mandator(mandatorId, "Secure Bank", "API Key test", true, false));

        CreatedApiKeyResponse created = apiKeyService.create(mandatorId, "payments-gateway", null, "admin-user");
        assertTrue(created.rawApiKey().startsWith("ygg_"));
        assertEquals(mandatorId, created.apiKey().mandatorId());
        assertTrue(created.apiKey().active());

        assertTrue(apiKeyService.authenticate(created.rawApiKey()).isPresent());
        assertEquals(mandatorId, apiKeyService.authenticate(created.rawApiKey()).orElseThrow().mandatorId());
        assertTrue(apiKeyService.authenticate("ygg_invalid_key").isEmpty());

        apiKeyService.revoke(mandatorId, created.apiKey().id());
        assertTrue(apiKeyService.authenticate(created.rawApiKey()).isEmpty());
        assertFalse(apiKeyService.listByMandator(mandatorId).get(0).active());
    }

    @Test
    void enforcesFourEyesDualControlPromotionWorkflow() {
        String mandatorId = "regulated-bank";
        mandatorService.save(new Mandator(mandatorId, "Regulated Bank", "4-eyes enforced", true, true));

        ModelRevision draft = ModelRevision.builder(mandatorId, "pix.fraud", "PIX Rules v1")
            .decisions(DecisionDefinition.fraudDefaults())
            .defaultDecision("APPROVE")
            .rules(List.of(
                Rule.builder("high-pix", "High PIX")
                    .priority(100)
                    .condition(ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 5000))
                    .score(90.0)
                    .decision("DECLINE")
                    .build()
            ))
            .build();

        ModelRevision challenger = revisionService.createChallenger(mandatorId, draft);

        // Direct 1-click promote MUST be blocked when dual-control is enabled
        assertThrows(RevisionGovernanceException.class, () -> revisionService.promote(mandatorId, challenger.id()));

        // Author requests promotion -> transitions to PENDING_APPROVAL
        PromotionRequest request = revisionService.requestPromotion(mandatorId, challenger.id(), "Pronto para go-live", "test-author");
        assertEquals(PromotionRequestStatus.PENDING, request.status());
        assertEquals(RevisionStatus.PENDING_APPROVAL, revisionService.getById(mandatorId, challenger.id()).status());

        // Self-approval MUST fail with 403 AccessDeniedException
        assertThrows(
            AccessDeniedException.class,
            () -> revisionService.approvePromotion(mandatorId, challenger.id(), "Auto-aprovando", "test-author")
        );

        // Independent second approver succeeds
        PromotionResult promoted = revisionService.approvePromotion(mandatorId, challenger.id(), "Revisado e aprovado", "test-approver");
        assertEquals(RevisionStatus.CHAMPION, promoted.newChampion().status());

        List<PromotionRequest> requests = revisionService.listPromotionRequests(mandatorId, 10);
        assertEquals(PromotionRequestStatus.APPROVED, requests.get(0).status());
        assertEquals("test-approver", requests.get(0).reviewedBy());

        // Emergency rollback works directly even under dual-control
        PromotionResult rolledBack = revisionService.rollbackToRevision(mandatorId, promoted.newChampion().id());
        assertEquals(RevisionStatus.CHAMPION, rolledBack.newChampion().status());
        assertEquals(2, rolledBack.newChampion().version());
    }
}
