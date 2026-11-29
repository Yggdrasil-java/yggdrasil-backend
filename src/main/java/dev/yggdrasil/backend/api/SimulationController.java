package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.application.SimulationService;
import dev.yggdrasil.backend.api.dto.RunSimulationRequest;
import dev.yggdrasil.core.simulation.SimulationReport;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/simulations")
public class SimulationController {

    private final SimulationService simulationService;

    public SimulationController(SimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @PostMapping
    public List<SimulationReport> runSimulation(
        @PathVariable String mandatorId,
        @RequestBody RunSimulationRequest request
    ) {
        return simulationService.runSimulation(
            mandatorId,
            request.championRevisionId(),
            request.modelKey(),
            request.challengerRevisionIds(),
            request.config(),
            request.historyQuery(),
            request.inlineEvents()
        );
    }
}
