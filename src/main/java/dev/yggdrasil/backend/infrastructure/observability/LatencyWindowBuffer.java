package dev.yggdrasil.backend.infrastructure.observability;

import dev.yggdrasil.backend.api.dto.LatencyPercentiles;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Lock-free bounded ring buffer tracking microsecond latency samples for percentile computation
 * ({@code p50}, {@code p95}, {@code p99}, {@code average}, {@code maximum}) without contention on
 * Java 25 Virtual Threads.
 */
final class LatencyWindowBuffer {

    private final int capacity;
    private final AtomicLongArray samples;
    private final AtomicLong writeSequence = new AtomicLong();

    LatencyWindowBuffer(int capacity) {
        this.capacity = Math.max(64, capacity);
        this.samples = new AtomicLongArray(this.capacity);
    }

    void record(long durationMicros) {
        long clamped = Math.max(0L, durationMicros);
        long index = writeSequence.getAndIncrement();
        samples.set((int) (index % capacity), clamped);
    }

    void reset() {
        writeSequence.set(0L);
        for (int i = 0; i < capacity; i++) {
            samples.set(i, 0L);
        }
    }

    LatencyPercentiles snapshot() {
        long totalWritten = writeSequence.get();
        if (totalWritten == 0L) {
            return LatencyPercentiles.empty();
        }
        int count = (int) Math.min(totalWritten, capacity);
        long[] copy = new long[count];
        double sum = 0.0;
        long max = 0L;
        for (int i = 0; i < count; i++) {
            long value = samples.get(i);
            copy[i] = value;
            sum += value;
            if (value > max) {
                max = value;
            }
        }
        Arrays.sort(copy);
        return new LatencyPercentiles(
            totalWritten,
            sum / count,
            percentile(copy, 0.50),
            percentile(copy, 0.95),
            percentile(copy, 0.99),
            max
        );
    }

    private static double percentile(long[] sorted, double ratio) {
        if (sorted.length == 0) {
            return 0.0;
        }
        int index = (int) Math.ceil(ratio * sorted.length) - 1;
        int clampedIndex = Math.max(0, Math.min(sorted.length - 1, index));
        return sorted[clampedIndex];
    }
}
