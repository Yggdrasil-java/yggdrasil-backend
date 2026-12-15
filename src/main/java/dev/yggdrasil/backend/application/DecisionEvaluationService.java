package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.backend.infrastructure.cache.CompiledRevisionCache;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.observability.EngineObservabilityRecorder;
import dev.yggdrasil.backend.infrastructure.persistence.AsyncWriteBehindPersistencePipeline;
import dev.yggdrasil.core.client.RuntimeModelSnapshot;
import dev.yggdrasil.core.engine.CompiledRevision;
import dev.yggdrasil.core.engine.EvaluationOptions;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.RuleEngine;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.governance.RevisionGovernanceException;
import dev.yggdrasil.core.masterdata.ReferenceList;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.validation.ModelRevisionValidator;
import dev.yggdrasil.core.validation.ValidationResult;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class DecisionEvaluationService {

    private final RuleEngine ruleEngine;
    private final CompiledRevisionCache revisionCache;
    private final ModelRevisionService revisionService;
    private final ReferenceListService referenceListService;
    private final ModelRevisionValidator revisionValidator;
    private final AsyncWriteBehindPersistencePipeline writeBehindPipeline;
    private final ShadowDeploymentService shadowDeploymentService;
    private final WebhookService webhookService;
    private final YggdrasilProperties properties;
    private final EngineObservabilityRecorder observabilityRecorder;
    private final ObservationRegistry observationRegistry;

    public DecisionEvaluationService(
        RuleEngine ruleEngine,
        CompiledRevisionCache revisionCache,
        ModelRevisionService revisionService,
        ReferenceListService referenceListService,
        ModelRevisionValidator revisionValidator,
        AsyncWriteBehindPersistencePipeline writeBehindPipeline,
        ShadowDeploymentService shadowDeploymentService,
        WebhookService webhookService,
        YggdrasilProperties properties,
        EngineObservabilityRecorder observabilityRecorder,
        ObservationRegistry observationRegistry
    ) {
        this.ruleEngine = ruleEngine;
        this.revisionCache = revisionCache;
        this.revisionService = revisionService;
        this.referenceListService = referenceListService;
        this.revisionValidator = revisionValidator;
        this.writeBehindPipeline = writeBehindPipeline;
        this.shadowDeploymentService = shadowDeploymentService;
        this.webhookService = webhookService;
        this.properties = properties;
        this.observabilityRecorder = observabilityRecorder;
        this.observationRegistry = observationRegistry;
    }

    public EvaluationResult evaluateLive(
        String mandatorId,
        String modelKey,
        EventRecord event,
        EvaluationOptions options
    ) {
        Observation observation = Observation.createNotStarted("yggdrasil.evaluation.live", observationRegistry)
            .lowCardinalityKeyValue("mandator", mandatorId == null ? "unknown" : mandatorId)
            .lowCardinalityKeyValue("modelKey", modelKey == null ? "unknown" : modelKey);

        return observation.observe(() -> {
            long startedNanos = System.nanoTime();
            try {
                CompiledRevision champion = revisionCache.getChampion(mandatorId, modelKey)
                    .orElseThrow(() -> new ResourceNotFoundException(
                        "No active CHAMPION found for mandator '" + mandatorId + "' and modelKey '" + modelKey + "'"
                    ));

                EventRecord scopedEvent = scopeEvent(mandatorId, event);
                EvaluationOptions effectiveOptions = options == null ? EvaluationOptions.defaults() : options;

                EvaluationResult result = ruleEngine.evaluate(champion, scopedEvent, effectiveOptions);
                long endToEndMicros = (System.nanoTime() - startedNanos) / 1_000L;

                observation.lowCardinalityKeyValue(
                    "decision",
                    result.decision() == null ? "NONE" : result.decision()
                );
                observabilityRecorder.recordEvaluation(result, endToEndMicros);

                if (properties.audit().recordEvaluations() && effectiveOptions.recordEvent()) {
                    writeBehindPipeline.submitAudit(result, properties.audit().shouldPersistTrace(result));
                }

                // Offload Live Shadow Challenger and outbound decision webhooks off the critical path
                shadowDeploymentService.triggerShadowIfApplicable(mandatorId, modelKey, scopedEvent, result);
                if (effectiveOptions.recordEvent()) {
                    webhookService.enqueueDecisionNotifications(result);
                }
                return result;
            } catch (RuntimeException ex) {
                observabilityRecorder.recordError(mandatorId, modelKey);
                throw ex;
            }
        });
    }

    public List<EvaluationResult> evaluateBatch(
        String mandatorId,
        String modelKey,
        List<EventRecord> events,
        EvaluationOptions options,
        boolean concurrent,
        int maxConcurrency
    ) {
        Observation observation = Observation.createNotStarted("yggdrasil.evaluation.batch", observationRegistry)
            .lowCardinalityKeyValue("mandator", mandatorId == null ? "unknown" : mandatorId)
            .lowCardinalityKeyValue("modelKey", modelKey == null ? "unknown" : modelKey)
            .lowCardinalityKeyValue("concurrent", String.valueOf(concurrent));

        return observation.observe(() -> {
            try {
                CompiledRevision champion = revisionCache.getChampion(mandatorId, modelKey)
                    .orElseThrow(() -> new ResourceNotFoundException(
                        "No active CHAMPION found for mandator '" + mandatorId + "' and modelKey '" + modelKey + "'"
                    ));

                List<EventRecord> scopedEvents = events == null
                    ? List.of()
                    : events.stream().map(e -> scopeEvent(mandatorId, e)).toList();

                EvaluationOptions effectiveOptions = options == null ? EvaluationOptions.defaults() : options;
                List<EvaluationResult> results = concurrent
                    ? ruleEngine.evaluateBatchConcurrent(champion, scopedEvents, effectiveOptions, maxConcurrency)
                    : ruleEngine.evaluateBatch(champion, scopedEvents, effectiveOptions);

                for (EvaluationResult result : results) {
                    observabilityRecorder.recordEvaluation(result);
                    if (properties.audit().recordEvaluations() && effectiveOptions.recordEvent()) {
                        writeBehindPipeline.submitAudit(result, properties.audit().shouldPersistTrace(result));
                    }
                    if (effectiveOptions.recordEvent()) {
                        webhookService.enqueueDecisionNotifications(result);
                    }
                }
                return results;
            } catch (RuntimeException ex) {
                observabilityRecorder.recordError(mandatorId, modelKey);
                throw ex;
            }
        });
    }

    /**
     * Evaluates an event in sandbox mode against any revision (Champion, Challenger, or Archived)
     * with {@code recordEvent=false} and {@code TraceLevel.FULL} for the Angular Playground UI.
     */
    public EvaluationResult evaluatePlayground(String mandatorId, String revisionId, EventRecord event) {
        Observation observation = Observation.createNotStarted("yggdrasil.evaluation.playground", observationRegistry)
            .lowCardinalityKeyValue("mandator", mandatorId == null ? "unknown" : mandatorId);

        return observation.observe(() -> {
            ModelRevision revision = revisionService.getById(mandatorId, revisionId);
            EventRecord scopedEvent = scopeEvent(mandatorId, event);
            CompiledRevision compiled = revisionCache.getOrCompileRevision(revision);
            return ruleEngine.evaluate(
                compiled,
                scopedEvent,
                new EvaluationOptions(false, TraceLevel.FULL)
            );
        });
    }

    /**
     * Stateless dry-run evaluation of an ad-hoc inline {@link ModelRevision} against a JSON event,
     * with full condition trace and zero persistence side effects.
     */
    public EvaluationResult evaluateInlineSandbox(ModelRevision draft, EventRecord event) {
        if (draft == null) {
            throw new IllegalArgumentException("ModelRevision must not be null");
        }
        String mandatorId = (draft.mandatorId() == null || draft.mandatorId().isBlank())
            ? "sandbox"
            : draft.mandatorId().trim();
        String key = (draft.key() == null || draft.key().isBlank())
            ? "sandbox.inline"
            : draft.key().trim();
        String id = (draft.id() == null || draft.id().isBlank())
            ? key + "-sandbox"
            : draft.id().trim();
        String name = (draft.name() == null || draft.name().isBlank())
            ? "Sandbox Inline"
            : draft.name().trim();
        int version = Math.max(1, draft.version());
        List<DecisionDefinition> decisions = draft.decisions().isEmpty()
            ? DecisionDefinition.fraudDefaults()
            : draft.decisions();
        String defaultDecision = (draft.defaultDecision() == null || draft.defaultDecision().isBlank())
            ? decisions.getFirst().code()
            : draft.defaultDecision().trim();

        ModelRevision normalized = new ModelRevision(
            id,
            mandatorId,
            key,
            name,
            draft.description(),
            version,
            draft.status(),
            draft.executionStrategy(),
            draft.attributes(),
            decisions,
            defaultDecision,
            draft.counters(),
            draft.precedents(),
            draft.rules(),
            draft.finalRules(),
            draft.defaultOutput()
        );

        ValidationResult validation = revisionValidator.validate(normalized);
        if (!validation.isValid()) {
            throw new RevisionGovernanceException(
                "A regra/modelo informado possui erros de validação.",
                validation.errors()
            );
        }

        Observation observation = Observation.createNotStarted("yggdrasil.evaluation.sandbox", observationRegistry)
            .lowCardinalityKeyValue("mandator", mandatorId);

        return observation.observe(() -> {
            EventRecord scopedEvent = scopeEvent(mandatorId, event);
            CompiledRevision compiled = CompiledRevision.compile(normalized);
            return ruleEngine.evaluate(
                compiled,
                scopedEvent,
                new EvaluationOptions(false, TraceLevel.FULL)
            );
        });
    }

    public RuntimeModelSnapshot exportRuntimeSnapshot(String mandatorId, String modelKey) {
        CompiledRevision champion = revisionCache.getChampion(mandatorId, modelKey)
            .orElseThrow(() -> new ResourceNotFoundException(
                "No active CHAMPION found for mandator '" + mandatorId + "' and modelKey '" + modelKey + "'"
            ));

        List<ReferenceList> lists = new ArrayList<>(referenceListService.listByMandator(null));
        lists.addAll(referenceListService.listByMandator(mandatorId));
        return new RuntimeModelSnapshot(
            mandatorId,
            modelKey,
            champion.revision(),
            lists,
            Instant.now()
        );
    }

    public long slaMaxEvaluationMillis() {
        return properties.performance().slaMaxEvaluationMillis();
    }

    private EventRecord scopeEvent(String mandatorId, EventRecord event) {
        if (event == null) {
            throw new IllegalArgumentException("Event payload must not be null");
        }
        if (mandatorId.equals(event.mandatorId())) {
            return event;
        }
        return new EventRecord(event.eventId(), mandatorId, event.timestamp(), event.facts(), event.actualLabel());
    }
}
