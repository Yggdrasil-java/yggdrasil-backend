package dev.yggdrasil.backend.application;


import dev.yggdrasil.core.masterdata.ListProvider;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.profiling.EventPage;
import dev.yggdrasil.core.profiling.EventQuery;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.profiling.EventSearchService;
import dev.yggdrasil.core.simulation.SimulationConfig;
import dev.yggdrasil.core.simulation.SimulationEngine;
import dev.yggdrasil.core.simulation.SimulationReport;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class SimulationService {

    private final ModelRevisionService revisionService;
    private final SimulationEngine simulationEngine;
    private final EventSearchService eventSearchService;
    private final ListProvider listProvider;

    public SimulationService(
        ModelRevisionService revisionService,
        SimulationEngine simulationEngine,
        EventSearchService eventSearchService,
        ListProvider listProvider
    ) {
        this.revisionService = revisionService;
        this.simulationEngine = simulationEngine;
        this.eventSearchService = eventSearchService;
        this.listProvider = listProvider;
    }

    /**
     * Runs Champion vs. one or more Challengers concurrently on Virtual Threads, sourcing
     * historical events either from an inline list or from a declarative {@link EventQuery}
     * against the SQLite event archive.
     */
    public List<SimulationReport> runSimulation(
        String mandatorId,
        String championRevisionId,
        String modelKey,
        List<String> challengerRevisionIds,
        SimulationConfig config,
        EventQuery historyQuery,
        List<EventRecord> inlineEvents
    ) {
        if (challengerRevisionIds == null || challengerRevisionIds.isEmpty()) {
            throw new IllegalArgumentException("At least one challengerRevisionId is required");
        }

        ModelRevision champion = (championRevisionId != null && !championRevisionId.isBlank())
            ? revisionService.getById(mandatorId, championRevisionId)
            : revisionService.getChampion(mandatorId, modelKey);

        List<ModelRevision> challengers = new ArrayList<>(challengerRevisionIds.size());
        for (String challengerId : challengerRevisionIds) {
            challengers.add(revisionService.getById(mandatorId, challengerId));
        }

        List<EventRecord> eventsToReplay;
        if (inlineEvents != null && !inlineEvents.isEmpty()) {
            eventsToReplay = inlineEvents.stream()
                .map(e -> mandatorId.equals(e.mandatorId())
                    ? e
                    : new EventRecord(e.eventId(), mandatorId, e.timestamp(), e.facts(), e.actualLabel()))
                .toList();
        } else {
            EventQuery scopedQuery = scopeQuery(mandatorId, historyQuery);
            EventPage page = eventSearchService.search(scopedQuery);
            eventsToReplay = page.items();
        }

        return simulationEngine.simulateChallengers(
            champion,
            challengers,
            eventsToReplay,
            config == null ? SimulationConfig.defaults() : config,
            listProvider
        );
    }

    private EventQuery scopeQuery(String mandatorId, EventQuery query) {
        if (query == null) {
            return EventQuery.builder(mandatorId)
                .limit(EventQuery.MAX_LIMIT)
                .build();
        }
        return new EventQuery(
            mandatorId,
            query.fromInclusive(),
            query.toInclusive(),
            query.actualLabel(),
            query.filter(),
            List.of(),
            List.of(),
            query.sortDirection(),
            query.offset(),
            query.limit()
        );
    }
}
