package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.domain.EvaluationAuditDetail;
import dev.yggdrasil.backend.domain.EvaluationAuditEntry;
import dev.yggdrasil.backend.domain.MandatorDecisionSummary;
import dev.yggdrasil.backend.application.EventHistoryService;
import dev.yggdrasil.backend.api.dto.IngestEventsRequest;
import dev.yggdrasil.backend.api.dto.IngestResponse;
import dev.yggdrasil.core.profiling.EventPage;
import dev.yggdrasil.core.profiling.EventQuery;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/events")
public class EventHistoryController {

    private final EventHistoryService historyService;

    public EventHistoryController(EventHistoryService historyService) {
        this.historyService = historyService;
    }

    @PostMapping("/search")
    public EventPage searchHistory(
        @PathVariable String mandatorId,
        @RequestBody(required = false) EventQuery query
    ) {
        return historyService.search(mandatorId, query);
    }

    @PostMapping("/ingest")
    public IngestResponse ingestBatch(
        @PathVariable String mandatorId,
        @RequestBody IngestEventsRequest request
    ) {
        int recorded = historyService.ingestBatch(mandatorId, request.events());
        return new IngestResponse(mandatorId, recorded);
    }

    @GetMapping("/audit")
    public List<EvaluationAuditEntry> listRecentAudit(
        @PathVariable String mandatorId,
        @RequestParam(defaultValue = "50") int limit
    ) {
        return historyService.recentEvaluations(mandatorId, limit);
    }

    @GetMapping("/audit/{auditId}")
    public EvaluationAuditDetail getAuditDetail(
        @PathVariable String mandatorId,
        @PathVariable long auditId
    ) {
        return historyService.evaluationAuditDetail(mandatorId, auditId);
    }

    @GetMapping("/summary")
    public MandatorDecisionSummary summarizeDecisions(@PathVariable String mandatorId) {
        return historyService.decisionSummary(mandatorId);
    }
}
