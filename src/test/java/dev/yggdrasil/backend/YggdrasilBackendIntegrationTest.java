package dev.yggdrasil.backend;

import dev.yggdrasil.backend.api.MetadataController;
import dev.yggdrasil.backend.api.ObservabilityController;
import dev.yggdrasil.backend.api.SystemStorageController;
import dev.yggdrasil.backend.api.dto.BackendObservabilitySnapshot;
import dev.yggdrasil.backend.api.dto.EngineMetadataResponse;
import dev.yggdrasil.backend.api.dto.StorageStatusResponse;
import dev.yggdrasil.backend.infrastructure.cache.CachedListProvider;
import dev.yggdrasil.backend.infrastructure.cache.CompiledRevisionCache;
import dev.yggdrasil.backend.infrastructure.configuration.CacheProvider;
import dev.yggdrasil.backend.infrastructure.configuration.DatabaseProvider;
import dev.yggdrasil.backend.infrastructure.persistence.HybridEventStore;
import dev.yggdrasil.backend.domain.EvaluationAuditDetail;
import dev.yggdrasil.backend.domain.EvaluationAuditEntry;
import dev.yggdrasil.backend.domain.MandatorDecisionSummary;
import dev.yggdrasil.backend.application.DecisionEvaluationService;
import dev.yggdrasil.backend.application.EventHistoryService;
import dev.yggdrasil.backend.application.MandatorService;
import dev.yggdrasil.backend.application.ModelRevisionService;
import dev.yggdrasil.backend.application.ReferenceListService;
import dev.yggdrasil.backend.application.SimulationService;
import dev.yggdrasil.core.engine.EvaluationOptions;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.governance.PromotionResult;
import dev.yggdrasil.core.governance.RevisionGovernanceException;
import dev.yggdrasil.core.model.AttributeDefinition;
import dev.yggdrasil.core.model.AttributeType;
import dev.yggdrasil.core.model.ConditionGroup;
import dev.yggdrasil.core.model.ConditionLeaf;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.FinalRule;
import dev.yggdrasil.core.model.Mandator;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.model.Rule;
import dev.yggdrasil.core.model.operator.ComparisonOperator;
import dev.yggdrasil.core.profiling.CounterDefinition;
import dev.yggdrasil.core.profiling.EventPage;
import dev.yggdrasil.core.profiling.EventQuery;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.profiling.PrecedentDefinition;
import dev.yggdrasil.core.profiling.SearchAggregation;
import dev.yggdrasil.core.profiling.SortDirection;
import dev.yggdrasil.core.simulation.SimulationConfig;
import dev.yggdrasil.core.simulation.SimulationReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class YggdrasilBackendIntegrationTest {

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void configureTempSqlite(DynamicPropertyRegistry registry) {
        registry.add("yggdrasil.storage.database", () -> "SQLITE");
        registry.add("yggdrasil.storage.cache", () -> "SQLITE");
        registry.add("yggdrasil.database.sqlite.path", () -> tempDir.resolve("yggdrasil-it.db").toString());
        registry.add("yggdrasil.cache.sqlite.path", () -> tempDir.resolve("yggdrasil-cache-it.db").toString());
        registry.add("yggdrasil.performance.async-write-behind", () -> "false");
        registry.add("yggdrasil.webhooks.dispatcher-enabled", () -> "false");
    }

    @Autowired
    private MandatorService mandatorService;

    @Autowired
    private ModelRevisionService revisionService;

    @Autowired
    private ReferenceListService listService;

    @Autowired
    private DecisionEvaluationService evaluationService;

    @Autowired
    private EventHistoryService historyService;

    @Autowired
    private SimulationService simulationService;

    @Autowired
    private MetadataController metadataController;

    @Autowired
    private ObservabilityController observabilityController;

    @Autowired
    private SystemStorageController storageController;

    @Autowired
    private CompiledRevisionCache revisionCache;

    @Autowired
    private CachedListProvider listProvider;

    @Autowired
    private HybridEventStore eventStore;

    @Test
    void executesFullLifecycleWithSqlitePersistenceCachingProfilingAndRollback() {
        String mandatorId = "payments-it";
        mandatorService.save(new Mandator(mandatorId, "Payments BR", "Integration test mandator", true));
        listService.upsert(mandatorId, "high_risk_bins", "Blocked BIN prefixes", false, Set.of("411111", "550000"));

        ModelRevision draft = ModelRevision.builder(mandatorId, "cards.fraud", "Cards Fraud Model")
            .attributes(List.of(
                AttributeDefinition.required("card.id", "Card ID", AttributeType.STRING),
                AttributeDefinition.required("card.number", "Card Number", AttributeType.STRING),
                AttributeDefinition.required("location", "Coordinates", AttributeType.GEOLOCATION)
            ))
            .decisions(DecisionDefinition.fraudDefaults())
            .defaultDecision("APPROVE")
            .counters(List.of(
                CounterDefinition.count("counter.card_tx_10m", "card.id", 600)
            ))
            .precedents(List.of(
                PrecedentDefinition.geoSpeedKilometersPerHour("precedent.gps_speed", "card.id", "location")
            ))
            .rules(List.of(
                Rule.builder("bin-watchlist", "High Risk BIN")
                    .priority(100)
                    .condition(ConditionLeaf.prefixInList("card.number", "high_risk_bins"))
                    .score(100.0)
                    .decision("DECLINE")
                    .reasonCodes("HIGH_RISK_BIN")
                    .build(),
                Rule.builder("gps-impossible-travel", "Impossible GPS Speed")
                    .priority(90)
                    .condition(ConditionLeaf.of("precedent.gps_speed", ComparisonOperator.GREATER_THAN, 900))
                    .score(90.0)
                    .reasonCodes("GPS_IMPOSSIBLE_TRAVEL")
                    .build(),
                Rule.builder("shadow-velocity", "Shadow Velocity Observer")
                    .priority(50)
                    .shadow()
                    .condition(ConditionLeaf.of("counter.card_tx_10m", ComparisonOperator.GREATER_THAN_OR_EQUALS, 2))
                    .score(50.0)
                    .reasonCodes("SHADOW_VELOCITY")
                    .build()
            ))
            .finalRules(List.of(
                FinalRule.builder("final-decline", "Decline Score >= 80")
                    .priority(100)
                    .condition(ConditionLeaf.of("_score", ComparisonOperator.GREATER_THAN_OR_EQUALS, 80))
                    .decision("DECLINE")
                    .build()
            ))
            .build();

        ModelRevision challenger = revisionService.createChallenger(mandatorId, draft);
        assertTrue(revisionService.validate(mandatorId, challenger.id()).isValid());

        PromotionResult promoted = revisionService.promote(mandatorId, challenger.id());
        assertEquals(RevisionStatus.CHAMPION, promoted.newChampion().status());

        // Champion is immutable
        assertThrows(RevisionGovernanceException.class, () ->
            revisionService.updateChallenger(mandatorId, promoted.newChampion().id(), draft)
        );

        Instant now = Instant.now();

        // 1. Legitimate transaction in Sao Paulo -> APPROVE
        EvaluationResult r1 = evaluationService.evaluateLive(
            mandatorId,
            "cards.fraud",
            EventRecord.of("it-1", mandatorId, now.minusSeconds(300), Map.of(
                "card", Map.of("id", "CARD-IT-1", "number", "4222220000111111"),
                "location", "-23.5505,-46.6333"
            )),
            new EvaluationOptions(true, TraceLevel.FULL)
        );
        assertEquals("APPROVE", r1.decision());
        assertEquals(1L, r1.derivedAttributes().get("counter.card_tx_10m"));

        // 2. Same card 5 minutes later in Rio de Janeiro (~357 km -> ~4284 km/h) -> DECLINE + shadow velocity hit!
        EvaluationResult r2 = evaluationService.evaluateLive(
            mandatorId,
            "cards.fraud",
            EventRecord.of("it-2", mandatorId, now, Map.of(
                "card", Map.of("id", "CARD-IT-1", "number", "4222220000111111"),
                "location", "-22.9068,-43.1729"
            )),
            new EvaluationOptions(true, TraceLevel.FULL)
        );
        assertEquals("DECLINE", r2.decision());
        assertTrue(r2.reasonCodes().contains("GPS_IMPOSSIBLE_TRAVEL"));
        assertEquals(1, r2.shadowMatchedRules().size());

        // 3. Blocked BIN prefix hit via CachedSqliteListProvider -> DECLINE
        EvaluationResult r3 = evaluationService.evaluateLive(
            mandatorId,
            "cards.fraud",
            EventRecord.of("it-3", mandatorId, now.plusSeconds(10), Map.of(
                "card", Map.of("id", "CARD-IT-2", "number", "4111119999888877"),
                "location", "-23.5505,-46.6333"
            )),
            new EvaluationOptions(true, TraceLevel.MATCHED_ONLY)
        );
        assertEquals("DECLINE", r3.decision());
        assertTrue(r3.reasonCodes().contains("HIGH_RISK_BIN"));

        // Evict L1 only -> next lookup must hit L2 SQLite cache transparently!
        revisionCache.evictLocalOnly(mandatorId, "cards.fraud");
        assertTrue(revisionCache.getChampion(mandatorId, "cards.fraud").isPresent());

        StorageStatusResponse storage = storageController.storageStatus();
        assertEquals(DatabaseProvider.SQLITE, storage.databaseProvider());
        assertEquals(CacheProvider.SQLITE, storage.cacheProvider());
        assertTrue(storage.cacheStatistics().hits() >= 1L);

        // Audit summary persisted in SQLite (with BPMN trace stored on alert decisions under ALERTS_ONLY)
        MandatorDecisionSummary summary = historyService.decisionSummary(mandatorId);
        assertEquals(3L, summary.totalEvaluations());
        assertEquals(1L, summary.decisionCounts().get("APPROVE"));
        assertEquals(2L, summary.decisionCounts().get("DECLINE"));

        List<EvaluationAuditEntry> recentAudit = historyService.recentEvaluations(mandatorId, 10);
        EvaluationAuditEntry declineEntry = recentAudit.stream()
            .filter(entry -> "DECLINE".equals(entry.decision()))
            .findFirst()
            .orElseThrow();
        assertTrue(declineEntry.hasTrace());
        EvaluationAuditDetail auditDetail = historyService.evaluationAuditDetail(mandatorId, declineEntry.id());
        assertNotNull(auditDetail.evaluationResult());
        assertFalse(auditDetail.evaluationResult().ruleTraces().isEmpty());

        // Real-time backend observability snapshot
        BackendObservabilitySnapshot observability = observabilityController.overview(mandatorId);
        assertEquals("UP", observability.status());
        assertTrue(observability.totalEvaluations() >= 3L);
        assertTrue(observability.totalAlerts() >= 2L);
        assertFalse(observability.timeline().isEmpty());
        assertFalse(observability.topRules().isEmpty());
        assertTrue(observability.jvm().availableProcessors() >= 1);

        // Clone -> Promote v2 -> Rollback to v1
        ModelRevision v2 = revisionService.cloneToChallenger(mandatorId, promoted.newChampion().id());
        PromotionResult v2Promoted = revisionService.promote(mandatorId, v2.id());
        assertEquals(2, v2Promoted.newChampion().version());

        PromotionResult rolledBack = revisionService.rollbackToRevision(mandatorId, promoted.newChampion().id());
        assertEquals(3, rolledBack.newChampion().version());
        assertEquals(RevisionStatus.CHAMPION, rolledBack.newChampion().status());
        assertFalse(revisionService.governanceAudit(mandatorId, 20).isEmpty());
    }

    @Test
    void searches3MonthSqliteHistoryWithAggregationsAndSimulatesChallengers() {
        String mandatorId = "retail-it";
        mandatorService.save(new Mandator(mandatorId, "Retail IT", "Search & Simulation", true));

        Instant ref = Instant.parse("2026-12-13T18:00:00Z");
        int ingested = historyService.ingestBatch(mandatorId, List.of(
            EventRecord.labeled("h-old", mandatorId, Instant.parse("2026-08-01T10:00:00Z"),
                Map.of("type", "PURCHASE", "amount", 5000, "customerId", "C1"), "LEGIT"),
            EventRecord.labeled("h-1", mandatorId, Instant.parse("2026-10-10T10:00:00Z"),
                Map.of("type", "PURCHASE", "amount", 3500, "customerId", "C1"), "FRAUD"),
            EventRecord.labeled("h-2", mandatorId, Instant.parse("2026-11-15T10:00:00Z"),
                Map.of("type", "PURCHASE", "amount", 6500, "customerId", "C2"), "FRAUD"),
            EventRecord.labeled("h-3", mandatorId, Instant.parse("2026-12-01T10:00:00Z"),
                Map.of("type", "PURCHASE", "amount", 1200, "customerId", "C1"), "LEGIT")
        ));
        assertEquals(4, ingested);

        EventPage searchPage = historyService.search(mandatorId, EventQuery.builder(mandatorId)
            .lastMonths(3, ref)
            .filter(ConditionGroup.and(
                ConditionLeaf.of("type", ComparisonOperator.EQUALS, "PURCHASE"),
                ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN, 3000)
            ))
            .aggregate(
                SearchAggregation.sum("totalAmount", "amount"),
                SearchAggregation.distinctCount("uniqueCustomers", "customerId")
            )
            .facetBy("customerId")
            .sortDirection(SortDirection.DESCENDING)
            .limit(10)
            .build());

        assertEquals(2L, searchPage.totalMatched());
        assertEquals("h-2", searchPage.items().get(0).eventId());
        assertEquals(0, new BigDecimal("10000").compareTo((BigDecimal) searchPage.aggregations().get("totalAmount")));
        assertEquals(2L, searchPage.aggregations().get("uniqueCustomers"));

        // Create Champion (>= 5000) and Challenger (>= 3000), simulate over SQLite history
        ModelRevision v1 = revisionService.createChallenger(mandatorId, buildThresholdRevision(mandatorId, "retail.rules", 5000));
        PromotionResult champResult = revisionService.promote(mandatorId, v1.id());

        ModelRevision v2 = revisionService.createChallenger(mandatorId, buildThresholdRevision(mandatorId, "retail.rules", 3000));

        List<SimulationReport> reports = simulationService.runSimulation(
            mandatorId,
            champResult.newChampion().id(),
            "retail.rules",
            List.of(v2.id()),
            SimulationConfig.fraudDefaults(),
            EventQuery.builder(mandatorId).lastMonths(3, ref).limit(100).build(),
            null
        );

        assertEquals(1, reports.size());
        SimulationReport report = reports.get(0);
        assertEquals(3, report.totalEvents());
        assertEquals(1L, report.changedEventCount());
        assertEquals(0.5, report.champion().confusionMetrics().catchRate(), 0.0001);
        assertEquals(1.0, report.challenger().confusionMetrics().catchRate(), 0.0001);

        // Verify RuntimeModelSnapshot export for YggdrasilEmbeddedClient SDK
        var snapshot = evaluationService.exportRuntimeSnapshot(mandatorId, "retail.rules");
        assertEquals(mandatorId, snapshot.mandatorId());
        assertEquals("retail.rules", snapshot.modelKey());
        assertEquals(champResult.newChampion().id(), snapshot.champion().id());

        // Verify metadata catalog and warm-up reload work cleanly
        EngineMetadataResponse metadata = metadataController.getMetadata();
        assertEquals(47, metadata.operators().size());
        assertEquals(7, metadata.operatorCategories().size());
        assertEquals(11, metadata.counterAggregations().size());
        listProvider.warmUp();
        eventStore.hydrateHotWindow();
    }

    private ModelRevision buildThresholdRevision(String mandatorId, String key, int minAmount) {
        return ModelRevision.builder(mandatorId, key, "Threshold " + minAmount)
            .decisions(DecisionDefinition.fraudDefaults())
            .defaultDecision("APPROVE")
            .rules(List.of(
                Rule.builder("amount-rule", "Amount >= " + minAmount)
                    .priority(100)
                    .condition(ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, minAmount))
                    .score(100.0)
                    .decision("DECLINE")
                    .build()
            ))
            .build();
    }
}
