package dev.yggdrasil.backend.infrastructure.configuration;

import dev.yggdrasil.backend.infrastructure.cache.CachedListProvider;
import dev.yggdrasil.backend.infrastructure.persistence.HybridEventStore;
import dev.yggdrasil.core.engine.RuleEngine;
import dev.yggdrasil.core.evaluator.OperatorRegistry;
import dev.yggdrasil.core.governance.ModelRevisionDiffer;
import dev.yggdrasil.core.governance.RevisionManager;
import dev.yggdrasil.core.profiling.EventSearchService;
import dev.yggdrasil.core.serialization.ModelSerializer;
import dev.yggdrasil.core.simulation.SimulationEngine;
import dev.yggdrasil.core.validation.ModelRevisionValidator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the framework-agnostic {@code yggdrasil-core} components with the backend's
 * SQLite-backed ports and Spring Boot 4's Jackson 3 {@link JsonMapper}.
 */
@Configuration
public class EngineConfiguration {

    @Bean
    public ModelSerializer modelSerializer(JsonMapper jsonMapper) {
        return new ModelSerializer(jsonMapper);
    }

    @Bean
    public OperatorRegistry operatorRegistry() {
        return OperatorRegistry.withDefaults();
    }

    @Bean
    public ModelRevisionValidator modelRevisionValidator() {
        return new ModelRevisionValidator();
    }

    @Bean
    public RevisionManager revisionManager(ModelRevisionValidator validator) {
        return new RevisionManager(validator);
    }

    @Bean
    public ModelRevisionDiffer modelRevisionDiffer() {
        return new ModelRevisionDiffer();
    }

    @Bean
    public RuleEngine ruleEngine(
        OperatorRegistry operatorRegistry,
        CachedListProvider listProvider,
        HybridEventStore eventStore
    ) {
        return RuleEngine.builder()
            .operatorRegistry(operatorRegistry)
            .listProvider(listProvider)
            .eventStore(eventStore)
            .build();
    }

    @Bean
    public SimulationEngine simulationEngine(RuleEngine ruleEngine) {
        return new SimulationEngine(ruleEngine);
    }

    @Bean
    public EventSearchService eventSearchService(
        HybridEventStore eventStore,
        CachedListProvider listProvider,
        OperatorRegistry operatorRegistry
    ) {
        return new EventSearchService(eventStore, listProvider, operatorRegistry);
    }
}
