package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.domain.WebhookOutboxMessage;
import dev.yggdrasil.backend.domain.WebhookOutboxStore;
import dev.yggdrasil.backend.domain.WebhookSubscription;
import dev.yggdrasil.backend.domain.WebhookSubscriptionStore;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.WebhookProperties;
import dev.yggdrasil.backend.infrastructure.observability.EngineObservabilityRecorder;
import dev.yggdrasil.backend.infrastructure.security.WebhookSignatureSigner;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Background Virtual-Thread dispatcher draining due {@link WebhookOutboxMessage} records,
 * signing payloads with HMAC-SHA256, and applying exponential backoff with Dead Letter fallback.
 */
@Component
public class WebhookOutboxDispatcher {

    private static final Logger LOGGER = LoggerFactory.getLogger(WebhookOutboxDispatcher.class);
    private static final long MAX_BACKOFF_SECONDS = 300L;

    private final WebhookOutboxStore outboxStore;
    private final WebhookSubscriptionStore subscriptionStore;
    private final WebhookProperties webhookProperties;
    private final EngineObservabilityRecorder observabilityRecorder;

    private final ExecutorService httpExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient httpClient;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Thread pollerThread;

    public WebhookOutboxDispatcher(
        WebhookOutboxStore outboxStore,
        WebhookSubscriptionStore subscriptionStore,
        YggdrasilProperties properties,
        EngineObservabilityRecorder observabilityRecorder
    ) {
        this.outboxStore = outboxStore;
        this.subscriptionStore = subscriptionStore;
        this.webhookProperties = properties.webhooks();
        this.observabilityRecorder = observabilityRecorder;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .executor(httpExecutor)
            .build();
    }

    @PostConstruct
    public void start() {
        if (!webhookProperties.dispatcherEnabled()) {
            return;
        }
        if (running.compareAndSet(false, true)) {
            this.pollerThread = Thread.ofVirtual()
                .name("yggdrasil-webhook-dispatcher")
                .start(this::pollLoop);
        }
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        Thread thread = this.pollerThread;
        if (thread != null) {
            thread.interrupt();
        }
        httpExecutor.shutdown();
    }

    /**
     * Immediately processes all currently due outbox entries (used by background loop and tests).
     */
    public int dispatchDueMessagesNow() {
        List<WebhookOutboxMessage> due = outboxStore.findDuePending(Instant.now(), webhookProperties.batchSize());
        if (due.isEmpty()) {
            return 0;
        }
        for (WebhookOutboxMessage message : due) {
            deliverMessage(message);
        }
        return due.size();
    }

    private void pollLoop() {
        long intervalMillis = webhookProperties.pollIntervalMillis();
        while (running.get()) {
            try {
                int processed = dispatchDueMessagesNow();
                if (processed == 0) {
                    Thread.sleep(intervalMillis);
                }
            } catch (InterruptedException e) {
                if (!running.get()) {
                    break;
                }
            } catch (Exception e) {
                LOGGER.warn("Webhook outbox poll cycle failed", e);
                try {
                    Thread.sleep(Math.max(intervalMillis, 1_000L));
                } catch (InterruptedException ie) {
                    if (!running.get()) {
                        break;
                    }
                }
            }
        }
    }

    private void deliverMessage(WebhookOutboxMessage message) {
        Optional<WebhookSubscription> subscriptionOpt = subscriptionStore.findById(
            message.mandatorId(),
            message.subscriptionId()
        );
        if (subscriptionOpt.isEmpty() || !subscriptionOpt.get().enabled()) {
            outboxStore.markDeadLetter(
                message.id(),
                message.attemptCount() + 1,
                null,
                "Webhook subscription was deleted or disabled"
            );
            observabilityRecorder.recordWebhookDelivery(message.mandatorId(), "DEAD_LETTER");
            return;
        }

        WebhookSubscription subscription = subscriptionOpt.get();
        int attempt = message.attemptCount() + 1;

        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(subscription.targetUrl()))
                .timeout(Duration.ofMillis(subscription.timeoutMillis()))
                .header("Content-Type", "application/json")
                .header("X-Yggdrasil-Event-Id", message.eventId())
                .header("X-Yggdrasil-Mandator", message.mandatorId())
                .header("X-Yggdrasil-Delivery-Id", String.valueOf(message.id()))
                .POST(HttpRequest.BodyPublishers.ofString(message.payloadJson()));

            String signature = WebhookSignatureSigner.sign(subscription.signingSecret(), message.payloadJson());
            if (signature != null) {
                reqBuilder.header("X-Yggdrasil-Signature-256", signature);
            }

            HttpResponse<String> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            int statusCode = response.statusCode();
            if (statusCode >= 200 && statusCode < 300) {
                outboxStore.markDelivered(message.id(), statusCode, Instant.now());
                observabilityRecorder.recordWebhookDelivery(message.mandatorId(), "DELIVERED");
                return;
            }
            handleFailure(message, attempt, statusCode, "HTTP " + statusCode);
        } catch (Exception e) {
            handleFailure(message, attempt, null, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void handleFailure(WebhookOutboxMessage message, int attempt, Integer httpStatus, String error) {
        if (attempt >= message.maxRetries()) {
            outboxStore.markDeadLetter(message.id(), attempt, httpStatus, error);
            observabilityRecorder.recordWebhookDelivery(message.mandatorId(), "DEAD_LETTER");
            return;
        }
        long delaySeconds = Math.min(MAX_BACKOFF_SECONDS, (1L << Math.min(attempt, 8)) * 2L);
        Instant nextAttempt = Instant.now().plusSeconds(delaySeconds);
        outboxStore.markRetryScheduled(message.id(), attempt, nextAttempt, httpStatus, error);
        observabilityRecorder.recordWebhookDelivery(message.mandatorId(), "RETRY");
    }
}
