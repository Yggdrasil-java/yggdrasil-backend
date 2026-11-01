package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.domain.EvaluationAuditDetail;
import dev.yggdrasil.backend.domain.EvaluationAuditEntry;
import dev.yggdrasil.backend.domain.EvaluationAuditStore;
import dev.yggdrasil.backend.domain.MandatorDecisionSummary;
import dev.yggdrasil.backend.infrastructure.persistence.HybridEventStore;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.core.profiling.EventPage;
import dev.yggdrasil.core.profiling.EventQuery;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.profiling.EventSearchService;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class EventHistoryService {

    private final EventSearchService eventSearchService;
    private final HybridEventStore eventStore;
    private final EvaluationAuditStore auditRepository;
    private final MandatorService mandatorService;

    public EventHistoryService(
        EventSearchService eventSearchService,
        HybridEventStore eventStore,
        EvaluationAuditStore auditRepository,
        MandatorService mandatorService
    ) {
        this.eventSearchService = eventSearchService;
        this.eventStore = eventStore;
        this.auditRepository = auditRepository;
        this.mandatorService = mandatorService;
    }

    public EventPage search(String mandatorId, EventQuery query) {
        mandatorService.requireExists(mandatorId);
        EventQuery scoped = query == null
            ? EventQuery.builder(mandatorId).build()
            : new EventQuery(
                mandatorId,
                query.fromInclusive(),
                query.toInclusive(),
                query.actualLabel(),
                query.filter(),
                query.aggregations(),
                query.facetFields(),
                query.sortDirection(),
                query.offset(),
                query.limit()
            );
        return eventSearchService.search(scoped);
    }

    public int ingestBatch(String mandatorId, List<EventRecord> events) {
        mandatorService.requireExists(mandatorId);
        if (events == null || events.isEmpty()) {
            return 0;
        }
        List<EventRecord> scoped = events.stream()
            .map(e -> mandatorId.equals(e.mandatorId())
                ? e
                : new EventRecord(e.eventId(), mandatorId, e.timestamp(), e.facts(), e.actualLabel()))
            .toList();
        return eventStore.recordBatch(scoped);
    }

    public List<EvaluationAuditEntry> recentEvaluations(String mandatorId, int limit) {
        mandatorService.requireExists(mandatorId);
        return auditRepository.findRecent(mandatorId, limit);
    }

    public EvaluationAuditDetail evaluationAuditDetail(String mandatorId, long auditId) {
        mandatorService.requireExists(mandatorId);
        return auditRepository.findDetailById(mandatorId, auditId)
            .orElseThrow(() -> new ResourceNotFoundException(
                "Evaluation audit entry " + auditId + " not found for mandator '" + mandatorId + "'"
            ));
    }

    public MandatorDecisionSummary decisionSummary(String mandatorId) {
        mandatorService.requireExists(mandatorId);
        return auditRepository.summarizeByMandator(mandatorId);
    }
}
