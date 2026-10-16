package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import dev.yggdrasil.backend.domain.WebhookDeliveryStatus;
import dev.yggdrasil.backend.domain.WebhookOutboxMessage;
import dev.yggdrasil.backend.domain.WebhookOutboxStore;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoWebhookOutboxStore implements WebhookOutboxStore {

    private final MongoCollection<Document> collection;
    private final AtomicLong sequence = new AtomicLong(System.currentTimeMillis());

    public MongoWebhookOutboxStore(MongoDatabase database) {
        this.collection = database.getCollection("webhook_outbox");
    }

    @Override
    public long enqueue(WebhookOutboxMessage message) {
        long id = sequence.incrementAndGet();
        Document doc = new Document("_id", id)
            .append("subscriptionId", message.subscriptionId())
            .append("mandatorId", message.mandatorId())
            .append("eventId", message.eventId())
            .append("decision", message.decision())
            .append("payloadJson", message.payloadJson())
            .append("status", message.status().name())
            .append("attemptCount", message.attemptCount())
            .append("maxRetries", message.maxRetries())
            .append("nextAttemptEpochMillis", message.nextAttemptAt().toEpochMilli())
            .append("nextAttemptIso", message.nextAttemptAt().toString())
            .append("lastHttpStatus", message.lastHttpStatus())
            .append("lastError", message.lastError())
            .append("createdAtIso", message.createdAt().toString())
            .append("deliveredAtIso", message.deliveredAt() == null ? null : message.deliveredAt().toString());
        collection.insertOne(doc);
        return id;
    }

    @Override
    public List<WebhookOutboxMessage> findDuePending(Instant now, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        List<WebhookOutboxMessage> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.and(
                Filters.eq("status", WebhookDeliveryStatus.PENDING.name()),
                Filters.lte("nextAttemptEpochMillis", now.toEpochMilli())
            ))
            .sort(Sorts.ascending("nextAttemptEpochMillis"))
            .limit(safeLimit)) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public List<WebhookOutboxMessage> findRecentByMandator(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        List<WebhookOutboxMessage> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.descending("_id"))
            .limit(safeLimit)) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public Optional<WebhookOutboxMessage> findById(String mandatorId, long messageId) {
        Document doc = collection.find(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("_id", messageId)
        )).first();
        return doc == null ? Optional.empty() : Optional.of(toModel(doc));
    }

    @Override
    public void markDelivered(long messageId, int httpStatus, Instant deliveredAt) {
        collection.updateOne(
            Filters.eq("_id", messageId),
            Updates.combine(
                Updates.set("status", WebhookDeliveryStatus.DELIVERED.name()),
                Updates.inc("attemptCount", 1),
                Updates.set("lastHttpStatus", httpStatus),
                Updates.set("lastError", null),
                Updates.set("deliveredAtIso", deliveredAt.toString())
            )
        );
    }

    @Override
    public void markRetryScheduled(
        long messageId,
        int attemptCount,
        Instant nextAttemptAt,
        Integer httpStatus,
        String error
    ) {
        collection.updateOne(
            Filters.eq("_id", messageId),
            Updates.combine(
                Updates.set("status", WebhookDeliveryStatus.PENDING.name()),
                Updates.set("attemptCount", attemptCount),
                Updates.set("nextAttemptEpochMillis", nextAttemptAt.toEpochMilli()),
                Updates.set("nextAttemptIso", nextAttemptAt.toString()),
                Updates.set("lastHttpStatus", httpStatus),
                Updates.set("lastError", truncateError(error))
            )
        );
    }

    @Override
    public void markDeadLetter(long messageId, int attemptCount, Integer httpStatus, String error) {
        collection.updateOne(
            Filters.eq("_id", messageId),
            Updates.combine(
                Updates.set("status", WebhookDeliveryStatus.DEAD_LETTER.name()),
                Updates.set("attemptCount", attemptCount),
                Updates.set("lastHttpStatus", httpStatus),
                Updates.set("lastError", truncateError(error))
            )
        );
    }

    @Override
    public boolean requeueForRetry(String mandatorId, long messageId, Instant nextAttemptAt) {
        return collection.updateOne(
            Filters.and(
                Filters.eq("mandatorId", mandatorId),
                Filters.eq("_id", messageId)
            ),
            Updates.combine(
                Updates.set("status", WebhookDeliveryStatus.PENDING.name()),
                Updates.set("attemptCount", 0),
                Updates.set("nextAttemptEpochMillis", nextAttemptAt.toEpochMilli()),
                Updates.set("nextAttemptIso", nextAttemptAt.toString()),
                Updates.set("lastError", null)
            )
        ).getMatchedCount() > 0;
    }

    @Override
    public long countByStatus(WebhookDeliveryStatus status) {
        return collection.countDocuments(Filters.eq("status", status.name()));
    }

    private WebhookOutboxMessage toModel(Document doc) {
        String deliveredAtIso = doc.getString("deliveredAtIso");
        return new WebhookOutboxMessage(
            doc.getLong("_id"),
            doc.getString("subscriptionId"),
            doc.getString("mandatorId"),
            doc.getString("eventId"),
            doc.getString("decision"),
            doc.getString("payloadJson"),
            WebhookDeliveryStatus.valueOf(doc.getString("status")),
            doc.getInteger("attemptCount", 0),
            doc.getInteger("maxRetries", 5),
            Instant.parse(doc.getString("nextAttemptIso")),
            doc.getInteger("lastHttpStatus"),
            doc.getString("lastError"),
            Instant.parse(doc.getString("createdAtIso")),
            deliveredAtIso == null ? null : Instant.parse(deliveredAtIso)
        );
    }

    private String truncateError(String error) {
        if (error == null) {
            return null;
        }
        return error.length() > 512 ? error.substring(0, 512) : error;
    }
}
