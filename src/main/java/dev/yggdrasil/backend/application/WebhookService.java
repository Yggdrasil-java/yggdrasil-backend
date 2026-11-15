package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.api.dto.WebhookPayload;
import dev.yggdrasil.backend.api.dto.WebhookSubscriptionRequest;
import dev.yggdrasil.backend.api.dto.WebhookSubscriptionResponse;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.backend.domain.WebhookDeliveryStatus;
import dev.yggdrasil.backend.domain.WebhookOutboxMessage;
import dev.yggdrasil.backend.domain.WebhookOutboxStore;
import dev.yggdrasil.backend.domain.WebhookSubscription;
import dev.yggdrasil.backend.domain.WebhookSubscriptionStore;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.engine.MatchedRule;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages outbound decision webhook subscriptions and enqueues matching evaluation results
 * into the durable transactional outbox without adding latency to live evaluations.
 */
@Service
public class WebhookService {

    private static final Logger LOGGER = LoggerFactory.getLogger(WebhookService.class);

    private final WebhookSubscriptionStore subscriptionStore;
    private final WebhookOutboxStore outboxStore;
    private final MandatorService mandatorService;
    private final ModelSerializer serializer;
    private final YggdrasilProperties properties;

    private final ConcurrentHashMap<String, List<WebhookSubscription>> enabledCacheByMandator = new ConcurrentHashMap<>();

    public WebhookService(
        WebhookSubscriptionStore subscriptionStore,
        WebhookOutboxStore outboxStore,
        MandatorService mandatorService,
        ModelSerializer serializer,
        YggdrasilProperties properties
    ) {
        this.subscriptionStore = subscriptionStore;
        this.outboxStore = outboxStore;
        this.mandatorService = mandatorService;
        this.serializer = serializer;
        this.properties = properties;
    }

    public WebhookSubscriptionResponse create(String mandatorId, WebhookSubscriptionRequest request) {
        mandatorService.requireExists(mandatorId);
        validateRequest(request);
        Instant now = Instant.now();
        WebhookSubscription subscription = new WebhookSubscription(
            UUID.randomUUID().toString(),
            mandatorId,
            request.name().trim(),
            request.targetUrl().trim(),
            blankToNull(request.signingSecret()),
            request.decisions() == null ? Set.of() : request.decisions(),
            request.enabled() == null || request.enabled(),
            request.timeoutMillis() != null ? request.timeoutMillis() : properties.webhooks().defaultTimeoutMillis(),
            request.maxRetries() != null ? request.maxRetries() : properties.webhooks().defaultMaxRetries(),
            now,
            now
        );
        subscriptionStore.save(subscription);
        enabledCacheByMandator.remove(mandatorId);
        return toResponse(subscription);
    }

    public WebhookSubscriptionResponse update(String mandatorId, String subscriptionId, WebhookSubscriptionRequest request) {
        mandatorService.requireExists(mandatorId);
        validateRequest(request);
        WebhookSubscription existing = subscriptionStore.findById(mandatorId, subscriptionId)
            .orElseThrow(() -> new ResourceNotFoundException("Webhook subscription not found: " + subscriptionId));

        String signingSecret = (request.signingSecret() == null || request.signingSecret().isBlank())
            ? existing.signingSecret()
            : request.signingSecret().trim();

        WebhookSubscription updated = new WebhookSubscription(
            existing.id(),
            mandatorId,
            request.name().trim(),
            request.targetUrl().trim(),
            signingSecret,
            request.decisions() == null ? Set.of() : request.decisions(),
            request.enabled() == null ? existing.enabled() : request.enabled(),
            request.timeoutMillis() != null ? request.timeoutMillis() : existing.timeoutMillis(),
            request.maxRetries() != null ? request.maxRetries() : existing.maxRetries(),
            existing.createdAt(),
            Instant.now()
        );
        subscriptionStore.save(updated);
        enabledCacheByMandator.remove(mandatorId);
        return toResponse(updated);
    }

    public List<WebhookSubscriptionResponse> listByMandator(String mandatorId) {
        mandatorService.requireExists(mandatorId);
        return subscriptionStore.findByMandator(mandatorId).stream()
            .map(this::toResponse)
            .toList();
    }

    public void delete(String mandatorId, String subscriptionId) {
        mandatorService.requireExists(mandatorId);
        enabledCacheByMandator.remove(mandatorId);
        if (!subscriptionStore.delete(mandatorId, subscriptionId)) {
            throw new ResourceNotFoundException("Webhook subscription not found: " + subscriptionId);
        }
    }

    public List<WebhookOutboxMessage> listDeliveries(String mandatorId, int limit) {
        mandatorService.requireExists(mandatorId);
        return outboxStore.findRecentByMandator(mandatorId, limit);
    }

    public WebhookOutboxMessage retryDelivery(String mandatorId, long deliveryId) {
        mandatorService.requireExists(mandatorId);
        if (!outboxStore.requeueForRetry(mandatorId, deliveryId, Instant.now())) {
            throw new ResourceNotFoundException("Webhook delivery not found: " + deliveryId);
        }
        return outboxStore.findById(mandatorId, deliveryId)
            .orElseThrow(() -> new ResourceNotFoundException("Webhook delivery not found: " + deliveryId));
    }

    /**
     * Enqueues matching webhook outbox entries asynchronously on a Virtual Thread when
     * {@code asyncWriteBehind} is enabled, or synchronously in direct mode.
     */
    public void enqueueDecisionNotifications(EvaluationResult result) {
        if (result == null || result.mandatorId() == null) {
            return;
        }
        List<WebhookSubscription> enabled = enabledCacheByMandator.computeIfAbsent(
            result.mandatorId(),
            subscriptionStore::findEnabledByMandator
        );
        if (enabled.isEmpty()) {
            return;
        }
        List<WebhookSubscription> matching = enabled.stream()
            .filter(sub -> sub.matchesDecision(result.decision()))
            .toList();
        if (matching.isEmpty()) {
            return;
        }

        Runnable enqueueTask = () -> persistOutboxEntries(result, matching);
        if (properties.performance().asyncWriteBehind()) {
            Thread.ofVirtual().name("yggdrasil-webhook-enqueue").start(enqueueTask);
        } else {
            enqueueTask.run();
        }
    }

    public long pendingDeliveryCount() {
        return outboxStore.countByStatus(WebhookDeliveryStatus.PENDING);
    }

    public long deadLetterDeliveryCount() {
        return outboxStore.countByStatus(WebhookDeliveryStatus.DEAD_LETTER);
    }

    private void persistOutboxEntries(EvaluationResult result, List<WebhookSubscription> subscriptions) {
        try {
            Instant now = Instant.now();
            List<String> matchedRuleIds = result.matchedRules().stream()
                .map(MatchedRule::ruleId)
                .toList();
            WebhookPayload payload = new WebhookPayload(
                result.eventId(),
                result.mandatorId(),
                result.revisionKey(),
                result.revisionId(),
                result.revisionVersion(),
                result.decision(),
                result.score(),
                result.reasonCodes(),
                matchedRuleIds,
                result.finalOutput(),
                result.totalDurationMicros(),
                now
            );
            String payloadJson = serializer.toJson(payload);
            for (WebhookSubscription subscription : subscriptions) {
                WebhookOutboxMessage message = new WebhookOutboxMessage(
                    0L,
                    subscription.id(),
                    result.mandatorId(),
                    result.eventId(),
                    result.decision(),
                    payloadJson,
                    WebhookDeliveryStatus.PENDING,
                    0,
                    subscription.maxRetries(),
                    now,
                    null,
                    null,
                    now,
                    null
                );
                outboxStore.enqueue(message);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to enqueue webhook notifications for event '{}'", result.eventId(), e);
        }
    }

    private void validateRequest(WebhookSubscriptionRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Webhook name must not be blank");
        }
        if (request.targetUrl() == null || request.targetUrl().isBlank()) {
            throw new IllegalArgumentException("Webhook targetUrl must not be blank");
        }
        URI uri;
        try {
            uri = URI.create(request.targetUrl().trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid webhook targetUrl: " + request.targetUrl());
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Webhook targetUrl must use http or https scheme");
        }
    }

    private WebhookSubscriptionResponse toResponse(WebhookSubscription subscription) {
        return new WebhookSubscriptionResponse(
            subscription.id(),
            subscription.mandatorId(),
            subscription.name(),
            subscription.targetUrl(),
            subscription.signingSecret() != null && !subscription.signingSecret().isBlank(),
            subscription.decisions(),
            subscription.enabled(),
            subscription.timeoutMillis(),
            subscription.maxRetries(),
            subscription.createdAt(),
            subscription.updatedAt()
        );
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
