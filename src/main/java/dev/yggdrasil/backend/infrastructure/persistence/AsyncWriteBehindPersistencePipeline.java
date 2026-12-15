package dev.yggdrasil.backend.infrastructure.persistence;

import dev.yggdrasil.backend.domain.EvaluationAuditStore;
import dev.yggdrasil.backend.domain.EvaluationAuditWriteItem;
import dev.yggdrasil.backend.domain.EventArchiveStore;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.PerformanceProperties;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.profiling.EventRecord;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Asynchronous write-behind batch persistence pipeline for event archive and evaluation audit writes.
 * <p>
 * Keeps disk I/O (SQLite / MongoDB) completely off the synchronous {@code /evaluate} critical path
 * to guarantee sub-second SLA compliance (typically &lt; 10ms p99), while preserving durability via
 * backpressure fallback and graceful shutdown draining.
 */
@Component
public class AsyncWriteBehindPersistencePipeline {

    private static final Logger LOGGER = LoggerFactory.getLogger(AsyncWriteBehindPersistencePipeline.class);

    private final EventArchiveStore eventArchiveStore;
    private final EvaluationAuditStore evaluationAuditStore;
    private final PerformanceProperties performanceProperties;

    private final ArrayBlockingQueue<EventRecord> eventQueue;
    private final ArrayBlockingQueue<EvaluationAuditWriteItem> auditQueue;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ReentrantLock flushLock = new ReentrantLock();
    private final LongAdder flushedEvents = new LongAdder();
    private final LongAdder flushedAudits = new LongAdder();
    private final LongAdder backpressureFallbacks = new LongAdder();

    private volatile Thread workerThread;

    public AsyncWriteBehindPersistencePipeline(
        EventArchiveStore eventArchiveStore,
        EvaluationAuditStore evaluationAuditStore,
        YggdrasilProperties properties
    ) {
        this.eventArchiveStore = eventArchiveStore;
        this.evaluationAuditStore = evaluationAuditStore;
        this.performanceProperties = properties.performance();
        int capacity = performanceProperties.writeBehindQueueCapacity();
        this.eventQueue = new ArrayBlockingQueue<>(capacity);
        this.auditQueue = new ArrayBlockingQueue<>(capacity);
    }

    @PostConstruct
    public void start() {
        if (!performanceProperties.asyncWriteBehind()) {
            return;
        }
        if (running.compareAndSet(false, true)) {
            this.workerThread = Thread.ofVirtual()
                .name("yggdrasil-write-behind")
                .start(this::runFlushLoop);
        }
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        Thread worker = this.workerThread;
        if (worker != null) {
            worker.interrupt();
            try {
                worker.join(3_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        flushNow();
    }

    public boolean isAsyncEnabled() {
        return performanceProperties.asyncWriteBehind();
    }

    public void submitEvent(EventRecord event) {
        if (event == null) {
            return;
        }
        if (!performanceProperties.asyncWriteBehind() || !running.get()) {
            eventArchiveStore.persist(event);
            flushedEvents.increment();
            return;
        }
        if (!eventQueue.offer(event)) {
            backpressureFallbacks.increment();
            eventArchiveStore.persist(event);
            flushedEvents.increment();
        }
    }

    public void submitAudit(EvaluationResult result, boolean includeTrace) {
        if (result == null) {
            return;
        }
        if (!performanceProperties.asyncWriteBehind() || !running.get()) {
            evaluationAuditStore.record(result, includeTrace);
            flushedAudits.increment();
            return;
        }
        if (!auditQueue.offer(new EvaluationAuditWriteItem(result, includeTrace))) {
            backpressureFallbacks.increment();
            evaluationAuditStore.record(result, includeTrace);
            flushedAudits.increment();
        }
    }

    /**
     * Drains all queued event and audit writes immediately (used on shutdown and in tests).
     */
    public void flushNow() {
        drainEventBatch(Integer.MAX_VALUE);
        drainAuditBatch(Integer.MAX_VALUE);
    }

    public int pendingEventWrites() {
        return eventQueue.size();
    }

    public int pendingAuditWrites() {
        return auditQueue.size();
    }

    public long totalFlushedEvents() {
        return flushedEvents.sum();
    }

    public long totalFlushedAudits() {
        return flushedAudits.sum();
    }

    public long backpressureFallbackCount() {
        return backpressureFallbacks.sum();
    }

    private void runFlushLoop() {
        int batchSize = performanceProperties.writeBehindBatchSize();
        long flushIntervalMillis = performanceProperties.writeBehindFlushIntervalMillis();
        while (running.get()) {
            try {
                boolean didWork = drainEventBatch(batchSize) | drainAuditBatch(batchSize);
                if (!didWork) {
                    Thread.sleep(flushIntervalMillis);
                }
            } catch (InterruptedException e) {
                if (!running.get()) {
                    break;
                }
            } catch (Exception e) {
                LOGGER.warn("Error flushing write-behind batch", e);
                try {
                    Thread.sleep(Math.max(flushIntervalMillis, 100L));
                } catch (InterruptedException ie) {
                    if (!running.get()) {
                        break;
                    }
                }
            }
        }
    }

    private boolean drainEventBatch(int maxBatch) {
        flushLock.lock();
        try {
            List<EventRecord> batch = new ArrayList<>(Math.min(maxBatch, 256));
            eventQueue.drainTo(batch, maxBatch);
            if (batch.isEmpty()) {
                return false;
            }
            try {
                int persisted = eventArchiveStore.persistBatch(batch);
                flushedEvents.add(persisted);
            } catch (Exception e) {
                LOGGER.error("Failed to persist event archive batch of {} items", batch.size(), e);
            }
            return true;
        } finally {
            flushLock.unlock();
        }
    }

    private boolean drainAuditBatch(int maxBatch) {
        flushLock.lock();
        try {
            List<EvaluationAuditWriteItem> batch = new ArrayList<>(Math.min(maxBatch, 256));
            auditQueue.drainTo(batch, maxBatch);
            if (batch.isEmpty()) {
                return false;
            }
            try {
                evaluationAuditStore.recordBatch(batch);
                flushedAudits.add(batch.size());
            } catch (Exception e) {
                LOGGER.error("Failed to persist evaluation audit batch of {} items", batch.size(), e);
            }
            return true;
        } finally {
            flushLock.unlock();
        }
    }
}
