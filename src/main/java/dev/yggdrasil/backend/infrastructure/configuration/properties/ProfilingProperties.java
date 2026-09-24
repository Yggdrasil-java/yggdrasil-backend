package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Behavioral profiling window, in-memory event bounds, and optional Redis Streams
 * cluster event replication settings under {@code yggdrasil.profiling}.
 */
public record ProfilingProperties(
    int hotWindowDays,
    int maxEventsInMemoryPerMandator,
    boolean redisEventReplicationEnabled,
    String redisStreamKey,
    long redisStreamMaxLength
) {
    public ProfilingProperties {
        hotWindowDays = hotWindowDays <= 0 ? 90 : hotWindowDays;
        maxEventsInMemoryPerMandator = maxEventsInMemoryPerMandator <= 0 ? 100_000 : maxEventsInMemoryPerMandator;
        redisStreamKey = (redisStreamKey == null || redisStreamKey.isBlank())
            ? "yggdrasil:events:stream"
            : redisStreamKey.trim();
        redisStreamMaxLength = redisStreamMaxLength <= 0 ? 50_000L : redisStreamMaxLength;
    }

    public static ProfilingProperties defaults() {
        return new ProfilingProperties(90, 100_000, false, "yggdrasil:events:stream", 50_000L);
    }
}
