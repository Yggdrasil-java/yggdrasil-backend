package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Asynchronous decision webhook outbox dispatcher settings under {@code yggdrasil.webhooks}.
 */
public record WebhookProperties(
    boolean dispatcherEnabled,
    long pollIntervalMillis,
    int batchSize,
    int defaultTimeoutMillis,
    int defaultMaxRetries
) {
    public WebhookProperties {
        pollIntervalMillis = pollIntervalMillis <= 0 ? 1_000L : pollIntervalMillis;
        batchSize = batchSize <= 0 ? 50 : batchSize;
        defaultTimeoutMillis = defaultTimeoutMillis <= 0 ? 3_000 : defaultTimeoutMillis;
        defaultMaxRetries = defaultMaxRetries <= 0 ? 5 : defaultMaxRetries;
    }

    public static WebhookProperties defaults() {
        return new WebhookProperties(true, 1_000L, 50, 3_000, 5);
    }
}
