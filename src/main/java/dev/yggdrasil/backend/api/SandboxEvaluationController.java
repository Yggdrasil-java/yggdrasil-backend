package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.EvaluateEventRequest;
import dev.yggdrasil.backend.api.dto.InlineSandboxEvaluateRequest;
import dev.yggdrasil.backend.application.DecisionEvaluationService;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.profiling.EventRecord;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Stateless sandbox endpoint for instant side-by-side testing of an inline rule definition
 * against a JSON event payload without requiring a saved revision or mandator.
 */
@RestController
@RequestMapping("/api/v1/sandbox")
public class SandboxEvaluationController {

    private final DecisionEvaluationService evaluationService;

    public SandboxEvaluationController(DecisionEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @PostMapping("/evaluate")
    public EvaluationResult evaluateInline(@RequestBody InlineSandboxEvaluateRequest request) {
        if (request == null || request.revision() == null) {
            throw new IllegalArgumentException("Informe a definição da regra/modelo em 'revision'.");
        }
        EvaluateEventRequest eventRequest = request.event();
        String mandatorId = (request.revision().mandatorId() != null && !request.revision().mandatorId().isBlank())
            ? request.revision().mandatorId()
            : "sandbox";

        EventRecord event = eventRequest == null
            ? new EventRecord("sandbox-event", mandatorId, null, Map.of(), null)
            : new EventRecord(
                eventRequest.eventId(),
                mandatorId,
                eventRequest.timestamp(),
                eventRequest.facts(),
                eventRequest.actualLabel()
            );

        return evaluationService.evaluateInlineSandbox(request.revision(), event);
    }
}
