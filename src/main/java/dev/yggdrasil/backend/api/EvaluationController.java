package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.EvaluateBatchRequest;
import dev.yggdrasil.backend.api.dto.EvaluateEventRequest;
import dev.yggdrasil.backend.application.DecisionEvaluationService;
import dev.yggdrasil.core.client.RuntimeModelSnapshot;
import dev.yggdrasil.core.engine.EvaluationOptions;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.profiling.EventRecord;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/evaluate")
public class EvaluationController {

    private final DecisionEvaluationService evaluationService;

    public EvaluationController(DecisionEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @PostMapping("/{modelKey}")
    public ResponseEntity<EvaluationResult> evaluateLive(
        @PathVariable String mandatorId,
        @PathVariable String modelKey,
        @RequestParam(defaultValue = "true") boolean recordEvent,
        @RequestParam(defaultValue = "MATCHED_ONLY") TraceLevel traceLevel,
        @RequestBody EvaluateEventRequest request
    ) {
        long startedNanos = System.nanoTime();
        EventRecord event = toEventRecord(mandatorId, request);
        EvaluationResult result = evaluationService.evaluateLive(
            mandatorId,
            modelKey,
            event,
            new EvaluationOptions(recordEvent, traceLevel)
        );
        long totalMicros = (System.nanoTime() - startedNanos) / 1_000L;
        long slaLimitMs = evaluationService.slaMaxEvaluationMillis();
        String slaStatus = (totalMicros <= slaLimitMs * 1_000L) ? "WITHIN_SLA" : "BREACHED";

        return ResponseEntity.ok()
            .header("X-Yggdrasil-Latency-Us", String.valueOf(totalMicros))
            .header("X-Yggdrasil-Sla-Limit-Ms", String.valueOf(slaLimitMs))
            .header("X-Yggdrasil-Sla-Status", slaStatus)
            .body(result);
    }

    @PostMapping("/{modelKey}/batch")
    public List<EvaluationResult> evaluateBatch(
        @PathVariable String mandatorId,
        @PathVariable String modelKey,
        @RequestBody EvaluateBatchRequest request
    ) {
        boolean recordEvent = request.recordEvent() != null ? request.recordEvent() : !request.concurrent();
        TraceLevel traceLevel = request.traceLevel() == null ? TraceLevel.NONE : request.traceLevel();
        int maxConcurrency = request.maxConcurrency() <= 0 ? 16 : request.maxConcurrency();

        List<EventRecord> events = request.events() == null
            ? List.of()
            : request.events().stream().map(r -> toEventRecord(mandatorId, r)).toList();

        return evaluationService.evaluateBatch(
            mandatorId,
            modelKey,
            events,
            new EvaluationOptions(recordEvent, traceLevel),
            request.concurrent(),
            maxConcurrency
        );
    }

    @GetMapping("/{modelKey}/snapshot")
    public RuntimeModelSnapshot exportRuntimeSnapshot(
        @PathVariable String mandatorId,
        @PathVariable String modelKey
    ) {
        return evaluationService.exportRuntimeSnapshot(mandatorId, modelKey);
    }

    @PostMapping("/revisions/{revisionId}/playground")
    public EvaluationResult evaluatePlayground(
        @PathVariable String mandatorId,
        @PathVariable String revisionId,
        @RequestBody EvaluateEventRequest request
    ) {
        EventRecord event = toEventRecord(mandatorId, request);
        return evaluationService.evaluatePlayground(mandatorId, revisionId, event);
    }

    private EventRecord toEventRecord(String mandatorId, EvaluateEventRequest request) {
        return new EventRecord(
            request.eventId(),
            mandatorId,
            request.timestamp(),
            request.facts(),
            request.actualLabel()
        );
    }
}
