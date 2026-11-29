package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.profiling.EventQuery;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.simulation.SimulationConfig;

import java.util.List;

/**
 * Payload for running a Champion vs. Challengers backtesting simulation.
 */
public record RunSimulationRequest(
    String championRevisionId,
    String modelKey,
    List<String> challengerRevisionIds,
    SimulationConfig config,
    EventQuery historyQuery,
    List<EventRecord> inlineEvents
) {
}
