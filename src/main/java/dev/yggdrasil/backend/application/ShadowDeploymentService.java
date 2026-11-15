package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.api.dto.ShadowDeploymentRequest;
import dev.yggdrasil.backend.domain.ModelRevisionStore;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.backend.domain.ShadowDeployment;
import dev.yggdrasil.backend.domain.ShadowDeploymentStore;
import dev.yggdrasil.backend.infrastructure.cache.CompiledRevisionCache;
import dev.yggdrasil.backend.infrastructure.observability.EngineObservabilityRecorder;
import dev.yggdrasil.core.engine.CompiledRevision;
import dev.yggdrasil.core.engine.EvaluationOptions;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.RuleEngine;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.profiling.EventRecord;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Manages Live Shadow Challenger deployments and executes sampled shadow evaluations
 * asynchronously on Virtual Threads without affecting live decision latency or event history.
 */
@Service
public class ShadowDeploymentService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ShadowDeploymentService.class);

    private final ShadowDeploymentStore shadowStore;
    private final ModelRevisionStore revisionStore;
    private final MandatorService mandatorService;
    private final CompiledRevisionCache revisionCache;
    private final RuleEngine ruleEngine;
    private final EngineObservabilityRecorder observabilityRecorder;

    private final ConcurrentHashMap<String, ShadowDeployment> activeShadowCache = new ConcurrentHashMap<>();

    public ShadowDeploymentService(
        ShadowDeploymentStore shadowStore,
        ModelRevisionStore revisionStore,
        MandatorService mandatorService,
        CompiledRevisionCache revisionCache,
        RuleEngine ruleEngine,
        EngineObservabilityRecorder observabilityRecorder
    ) {
        this.shadowStore = shadowStore;
        this.revisionStore = revisionStore;
        this.mandatorService = mandatorService;
        this.revisionCache = revisionCache;
        this.ruleEngine = ruleEngine;
        this.observabilityRecorder = observabilityRecorder;
    }

    @PostConstruct
    public void hydrateActiveShadows() {
        for (ShadowDeployment deployment : shadowStore.findAllEnabled()) {
            activeShadowCache.put(deployment.id(), deployment);
        }
    }

    public ShadowDeployment configure(String mandatorId, ShadowDeploymentRequest request, String actor) {
        mandatorService.requireExists(mandatorId);
        if (request == null || request.modelKey() == null || request.modelKey().isBlank()) {
            throw new IllegalArgumentException("modelKey must not be blank");
        }
        if (request.challengerRevisionId() == null || request.challengerRevisionId().isBlank()) {
            throw new IllegalArgumentException("challengerRevisionId must not be blank");
        }

        ModelRevision challenger = revisionStore.findById(request.challengerRevisionId())
            .filter(rev -> mandatorId.equals(rev.mandatorId()))
            .orElseThrow(() -> new ResourceNotFoundException(
                "Challenger revision not found: " + request.challengerRevisionId()
            ));
        if (!request.modelKey().equals(challenger.key())) {
            throw new IllegalArgumentException(
                "Revision '" + challenger.id() + "' belongs to modelKey '" + challenger.key()
                    + "', not '" + request.modelKey() + "'"
            );
        }

        String id = ShadowDeployment.keyOf(mandatorId, request.modelKey());
        ShadowDeployment deployment = new ShadowDeployment(
            id,
            mandatorId,
            request.modelKey(),
            challenger.id(),
            request.samplingPercentage(),
            request.enabled(),
            actor,
            Instant.now()
        );
        shadowStore.upsert(deployment);
        if (deployment.enabled()) {
            activeShadowCache.put(id, deployment);
            revisionCache.getOrCompileRevision(challenger);
        } else {
            activeShadowCache.remove(id);
        }
        return deployment;
    }

    public List<ShadowDeployment> listByMandator(String mandatorId) {
        mandatorService.requireExists(mandatorId);
        return shadowStore.findByMandator(mandatorId);
    }

    public Optional<ShadowDeployment> find(String mandatorId, String modelKey) {
        return shadowStore.find(mandatorId, modelKey);
    }

    public void delete(String mandatorId, String modelKey) {
        mandatorService.requireExists(mandatorId);
        activeShadowCache.remove(ShadowDeployment.keyOf(mandatorId, modelKey));
        if (!shadowStore.delete(mandatorId, modelKey)) {
            throw new ResourceNotFoundException("Shadow deployment not found for modelKey: " + modelKey);
        }
    }

    public int activeShadowCount() {
        return activeShadowCache.size();
    }

    /**
     * Triggers an asynchronous shadow evaluation if an enabled {@link ShadowDeployment} matches
     * the incoming live traffic and passes the configured sampling rate.
     */
    public void triggerShadowIfApplicable(
        String mandatorId,
        String modelKey,
        EventRecord scopedEvent,
        EvaluationResult championResult
    ) {
        ShadowDeployment deployment = activeShadowCache.get(ShadowDeployment.keyOf(mandatorId, modelKey));
        if (deployment == null || !deployment.enabled()) {
            return;
        }
        if (deployment.samplingPercentage() < 100
            && ThreadLocalRandom.current().nextInt(100) >= deployment.samplingPercentage()) {
            return;
        }

        Thread.ofVirtual()
            .name("yggdrasil-shadow-eval")
            .start(() -> executeShadowEvaluation(deployment, scopedEvent, championResult));
    }

    /**
     * Synchronous helper used by tests to verify shadow divergence calculation deterministically.
     */
    public Optional<EvaluationResult> executeShadowSynchronously(
        String mandatorId,
        String modelKey,
        EventRecord scopedEvent,
        EvaluationResult championResult
    ) {
        ShadowDeployment deployment = activeShadowCache.get(ShadowDeployment.keyOf(mandatorId, modelKey));
        if (deployment == null || !deployment.enabled()) {
            return Optional.empty();
        }
        return Optional.ofNullable(executeShadowEvaluation(deployment, scopedEvent, championResult));
    }

    private EvaluationResult executeShadowEvaluation(
        ShadowDeployment deployment,
        EventRecord scopedEvent,
        EvaluationResult championResult
    ) {
        try {
            Optional<ModelRevision> challengerOpt = revisionStore.findById(deployment.challengerRevisionId())
                .filter(rev -> deployment.mandatorId().equals(rev.mandatorId()));
            if (challengerOpt.isEmpty()) {
                activeShadowCache.remove(deployment.id());
                return null;
            }
            CompiledRevision compiled = revisionCache.getOrCompileRevision(challengerOpt.get());
            EvaluationResult shadowResult = ruleEngine.evaluate(
                compiled,
                scopedEvent,
                new EvaluationOptions(false, TraceLevel.NONE)
            );
            boolean diverged = !Objects.equals(championResult.decision(), shadowResult.decision());
            observabilityRecorder.recordShadowEvaluation(
                deployment.mandatorId(),
                deployment.modelKey(),
                championResult.decision(),
                shadowResult.decision(),
                diverged,
                shadowResult.totalDurationMicros()
            );
            return shadowResult;
        } catch (Exception e) {
            LOGGER.warn(
                "Shadow challenger evaluation failed for mandator='{}' modelKey='{}' revision='{}'",
                deployment.mandatorId(),
                deployment.modelKey(),
                deployment.challengerRevisionId(),
                e
            );
            return null;
        }
    }
}
