package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.BackendObservabilitySnapshot;
import dev.yggdrasil.backend.infrastructure.observability.EngineObservabilityRecorder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/observability")
public class ObservabilityController {

    private final EngineObservabilityRecorder observabilityRecorder;

    public ObservabilityController(EngineObservabilityRecorder observabilityRecorder) {
        this.observabilityRecorder = observabilityRecorder;
    }

    @GetMapping("/overview")
    public BackendObservabilitySnapshot overview(@RequestParam(required = false) String mandatorId) {
        return observabilityRecorder.snapshot(mandatorId);
    }

    @PostMapping("/reset")
    public BackendObservabilitySnapshot reset(@RequestParam(required = false) String mandatorId) {
        observabilityRecorder.reset();
        return observabilityRecorder.snapshot(mandatorId);
    }
}
