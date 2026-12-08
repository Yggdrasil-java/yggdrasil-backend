package dev.yggdrasil.backend;

import com.sun.net.httpserver.HttpServer;
import dev.yggdrasil.backend.api.EvaluationController;
import dev.yggdrasil.backend.api.ObservabilityController;
import dev.yggdrasil.backend.api.dto.BackendObservabilitySnapshot;
import dev.yggdrasil.backend.api.dto.CreatedApiKeyResponse;
import dev.yggdrasil.backend.api.dto.EvaluateEventRequest;
import dev.yggdrasil.backend.api.dto.ShadowDeploymentRequest;
import dev.yggdrasil.backend.api.dto.WebhookSubscriptionRequest;
import dev.yggdrasil.backend.api.dto.WebhookSubscriptionResponse;
import dev.yggdrasil.backend.application.ApiKeyService;
import dev.yggdrasil.backend.application.MandatorService;
import dev.yggdrasil.backend.application.ModelRevisionService;
import dev.yggdrasil.backend.application.ShadowDeploymentService;
import dev.yggdrasil.backend.application.WebhookOutboxDispatcher;
import dev.yggdrasil.backend.application.WebhookService;
import dev.yggdrasil.backend.domain.EvaluationAuditStore;
import dev.yggdrasil.backend.domain.WebhookDeliveryStatus;
import dev.yggdrasil.backend.domain.WebhookOutboxMessage;
import dev.yggdrasil.backend.infrastructure.persistence.AsyncWriteBehindPersistencePipeline;
import dev.yggdrasil.backend.infrastructure.security.WebhookSignatureSigner;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.model.ConditionLeaf;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.Mandator;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.Rule;
import dev.yggdrasil.core.model.operator.ComparisonOperator;
import dev.yggdrasil.core.profiling.EventRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class Wave3ScaleAndPerformanceTest {

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void configureTempSqlite(DynamicPropertyRegistry registry) {
        registry.add("yggdrasil.storage.database", () -> "SQLITE");
        registry.add("yggdrasil.storage.cache", () -> "SQLITE");
        registry.add("yggdrasil.database.sqlite.path", () -> tempDir.resolve("yggdrasil-wave3.db").toString());
        registry.add("yggdrasil.cache.sqlite.path", () -> tempDir.resolve("yggdrasil-wave3-cache.db").toString());
        registry.add("yggdrasil.performance.async-write-behind", () -> "true");
        registry.add("yggdrasil.performance.sla-max-evaluation-millis", () -> "1000");
        registry.add("yggdrasil.webhooks.dispatcher-enabled", () -> "false");
    }

    @Autowired
    private MandatorService mandatorService;

    @Autowired
    private ModelRevisionService revisionService;

    @Autowired
    private EvaluationController evaluationController;

    @Autowired
    private ShadowDeploymentService shadowDeploymentService;

    @Autowired
    private WebhookService webhookService;

    @Autowired
    private WebhookOutboxDispatcher webhookDispatcher;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private AsyncWriteBehindPersistencePipeline writeBehindPipeline;

    @Autowired
    private EvaluationAuditStore auditStore;

    @Autowired
    private ObservabilityController observabilityController;

    @Test
    void asyncWriteBehindSlaHeadersShadowDivergenceAndWebhookOutboxWorkEndToEnd() throws Exception {
        String mandatorId = "scale-bank";
        String modelKey = "pix-realtime";
        mandatorService.save(new Mandator(mandatorId, "Scale Bank", "Wave 3 test", true, false));

        // 1. Champion v1 declines above 5000
        ModelRevision v1Draft = ModelRevision.builder(mandatorId, modelKey, "PIX Realtime v1")
            .id("rev-scale-v1")
            .version(1)
            .defaultDecision("APPROVE")
            .decisions(List.of(
                new DecisionDefinition("APPROVE", "Approve", 0, "#10b981"),
                new DecisionDefinition("DECLINE", "Decline", 100, "#ef4444")
            ))
            .rules(List.of(
                Rule.builder("R-HIGH", "High Value")
                    .priority(10)
                    .condition(ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN, 5000))
                    .score(90.0)
                    .decision("DECLINE")
                    .reasonCodes(List.of("HIGH_AMOUNT"))
                    .build()
            ))
            .build();
        ModelRevision v1 = revisionService.createChallenger(mandatorId, v1Draft);
        revisionService.promote(mandatorId, v1.id());

        // 2. Challenger v2 tightens threshold to 1000 -> will diverge on amount=2500
        ModelRevision v2Draft = ModelRevision.builder(mandatorId, modelKey, "PIX Realtime v2")
            .id("rev-scale-v2")
            .version(2)
            .defaultDecision("APPROVE")
            .decisions(List.of(
                new DecisionDefinition("APPROVE", "Approve", 0, "#10b981"),
                new DecisionDefinition("DECLINE", "Decline", 100, "#ef4444")
            ))
            .rules(List.of(
                Rule.builder("R-HIGH", "High Value Stricter")
                    .priority(10)
                    .condition(ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN, 1000))
                    .score(95.0)
                    .decision("DECLINE")
                    .reasonCodes(List.of("HIGH_AMOUNT_STRICT"))
                    .build()
            ))
            .build();
        ModelRevision v2 = revisionService.createChallenger(mandatorId, v2Draft);

        // Configure 100% Live Shadow Challenger
        shadowDeploymentService.configure(
            mandatorId,
            new ShadowDeploymentRequest(modelKey, v2.id(), 100, true),
            "approver"
        );
        assertEquals(1, shadowDeploymentService.activeShadowCount());

        // 3. Spin up local HTTP receiver to verify HMAC-SHA256 signature + retry backoff + delivery
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<String> receivedBody = new AtomicReference<>();
        AtomicReference<String> receivedSignature = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/hook", exchange -> {
            byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
            receivedBody.set(new String(bodyBytes, StandardCharsets.UTF_8));
            receivedSignature.set(exchange.getRequestHeaders().getFirst("X-Yggdrasil-Signature-256"));
            int call = attempts.incrementAndGet();
            int status = (call == 1) ? 500 : 200;
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();

        try {
            String secret = "super-secret-hmac-key";
            WebhookSubscriptionResponse sub = webhookService.create(
                mandatorId,
                new WebhookSubscriptionRequest(
                    "Fraud Alerts Hook",
                    "http://127.0.0.1:" + port + "/hook",
                    secret,
                    Set.of("DECLINE"),
                    true,
                    2000,
                    3
                )
            );
            assertTrue(sub.hasSigningSecret());

            // 4. Live evaluation via Controller -> verify SLA headers + async write-behind flush
            EvaluateEventRequest approveReq = new EvaluateEventRequest(
                "evt-w3-shadow",
                Instant.now(),
                Map.of("amount", 2500),
                null
            );
            ResponseEntity<EvaluationResult> response = evaluationController.evaluateLive(
                mandatorId,
                modelKey,
                true,
                TraceLevel.MATCHED_ONLY,
                approveReq
            );
            assertEquals("APPROVE", response.getBody().decision());
            assertEquals("WITHIN_SLA", response.getHeaders().getFirst("X-Yggdrasil-Sla-Status"));
            assertEquals("1000", response.getHeaders().getFirst("X-Yggdrasil-Sla-Limit-Ms"));
            assertNotNull(response.getHeaders().getFirst("X-Yggdrasil-Latency-Us"));

            // Deterministic shadow check
            EventRecord shadowEvent = new EventRecord(
                "evt-w3-shadow-sync",
                mandatorId,
                Instant.now(),
                Map.of("amount", 2500),
                null
            );
            EvaluationResult shadowResult = shadowDeploymentService
                .executeShadowSynchronously(mandatorId, modelKey, shadowEvent, response.getBody())
                .orElseThrow();
            assertEquals("DECLINE", shadowResult.decision());

            // Trigger a DECLINE event that matches webhook filter
            EvaluateEventRequest declineReq = new EvaluateEventRequest(
                "evt-w3-decline",
                Instant.now(),
                Map.of("amount", 9000),
                null
            );
            ResponseEntity<EvaluationResult> declineResponse = evaluationController.evaluateLive(
                mandatorId,
                modelKey,
                true,
                TraceLevel.MATCHED_ONLY,
                declineReq
            );
            assertEquals("DECLINE", declineResponse.getBody().decision());

            writeBehindPipeline.flushNow();
            assertTrue(auditStore.findRecent(mandatorId, 10).size() >= 2);

            // Wait briefly for async virtual-thread webhook enqueue, then dispatch
            List<WebhookOutboxMessage> deliveries = List.of();
            for (int i = 0; i < 40; i++) {
                deliveries = webhookService.listDeliveries(mandatorId, 20);
                if (!deliveries.isEmpty()) {
                    break;
                }
                Thread.sleep(25L);
            }
            assertEquals(1, deliveries.size());
            long deliveryId = deliveries.get(0).id();

            // 1st attempt returns HTTP 500 -> scheduled for retry
            webhookDispatcher.dispatchDueMessagesNow();
            WebhookOutboxMessage afterFirstAttempt = webhookService.listDeliveries(mandatorId, 20).get(0);
            assertEquals(WebhookDeliveryStatus.PENDING, afterFirstAttempt.status());
            assertEquals(1, afterFirstAttempt.attemptCount());
            assertEquals(500, afterFirstAttempt.lastHttpStatus());

            // Requeue immediately & 2nd attempt succeeds with HTTP 200 + valid HMAC signature
            webhookService.retryDelivery(mandatorId, deliveryId);
            webhookDispatcher.dispatchDueMessagesNow();
            WebhookOutboxMessage afterSecondAttempt = webhookService.listDeliveries(mandatorId, 20).get(0);
            assertEquals(WebhookDeliveryStatus.DELIVERED, afterSecondAttempt.status());
            assertEquals(200, afterSecondAttempt.lastHttpStatus());
            assertNotNull(receivedBody.get());
            assertEquals(
                WebhookSignatureSigner.sign(secret, receivedBody.get()),
                receivedSignature.get()
            );

            // 5. L1 API key cache + immediate revocation eviction
            CreatedApiKeyResponse createdKey = apiKeyService.create(mandatorId, "hot-eval-key", null, "admin");
            assertTrue(apiKeyService.authenticate(createdKey.rawApiKey()).isPresent());
            assertTrue(apiKeyService.cachedActiveKeyCount() >= 1);
            apiKeyService.revoke(mandatorId, createdKey.apiKey().id());
            assertFalse(apiKeyService.authenticate(createdKey.rawApiKey()).isPresent());

            // 6. Observability snapshot exposes Onda 3 scale metrics
            BackendObservabilitySnapshot snapshot = observabilityController.overview(mandatorId);
            assertNotNull(snapshot.scale());
            assertTrue(snapshot.scale().asyncWriteBehindEnabled());
            assertEquals(1000L, snapshot.scale().slaMaxEvaluationMillis());
            assertTrue(snapshot.scale().shadowEvaluationsTotal() >= 1);
            assertTrue(snapshot.scale().shadowDivergencesTotal() >= 1);
            assertTrue(snapshot.scale().webhookDeliveriesTotal() >= 1);
        } finally {
            server.stop(0);
        }
    }
}
