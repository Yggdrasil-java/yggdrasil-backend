package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOneModel;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.WriteModel;
import dev.yggdrasil.backend.domain.EventArchiveStore;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoEventArchiveStore implements EventArchiveStore {

    private final MongoCollection<Document> collection;
    private final ModelSerializer serializer;

    public MongoEventArchiveStore(MongoDatabase database, ModelSerializer serializer) {
        this.collection = database.getCollection("events");
        this.serializer = serializer;
    }

    @Override
    public void persist(EventRecord event) {
        collection.replaceOne(
            Filters.eq("_id", event.eventId()),
            toDocument(event),
            new ReplaceOptions().upsert(true)
        );
    }

    @Override
    public int persistBatch(List<EventRecord> events) {
        if (events == null || events.isEmpty()) {
            return 0;
        }
        List<WriteModel<Document>> writes = new ArrayList<>(events.size());
        ReplaceOptions upsert = new ReplaceOptions().upsert(true);
        for (EventRecord event : events) {
            if (event != null) {
                writes.add(new ReplaceOneModel<>(Filters.eq("_id", event.eventId()), toDocument(event), upsert));
            }
        }
        if (!writes.isEmpty()) {
            collection.bulkWrite(writes);
        }
        return writes.size();
    }

    @Override
    public List<EventRecord> findRecentSince(Instant cutoffInclusive) {
        List<EventRecord> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.gte("timestampEpochMillis", cutoffInclusive.toEpochMilli()))
            .sort(Sorts.ascending("timestampEpochMillis"))) {
            results.add(toEventRecord(doc));
        }
        return results;
    }

    @Override
    public List<EventRecord> findByTimeRange(String mandatorId, Instant fromInclusive, Instant toInclusive) {
        List<Bson> filters = new ArrayList<>(3);
        filters.add(Filters.eq("mandatorId", mandatorId));
        if (fromInclusive != null) {
            filters.add(Filters.gte("timestampEpochMillis", fromInclusive.toEpochMilli()));
        }
        if (toInclusive != null) {
            filters.add(Filters.lte("timestampEpochMillis", toInclusive.toEpochMilli()));
        }
        List<EventRecord> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.and(filters)).sort(Sorts.ascending("timestampEpochMillis"))) {
            results.add(toEventRecord(doc));
        }
        return results;
    }

    private Document toDocument(EventRecord event) {
        String mandatorScope = (event.mandatorId() == null || event.mandatorId().isBlank())
            ? "__DEFAULT__"
            : event.mandatorId();
        return new Document("_id", event.eventId())
            .append("mandatorId", mandatorScope)
            .append("timestampEpochMillis", event.timestamp().toEpochMilli())
            .append("timestampIso", event.timestamp().toString())
            .append("actualLabel", event.actualLabel())
            .append("factsJson", serializer.toJson(event.facts()));
    }

    private EventRecord toEventRecord(Document doc) {
        Map<String, Object> facts = serializer.mapFromJson(doc.getString("factsJson"));
        return new EventRecord(
            doc.getString("_id"),
            doc.getString("mandatorId"),
            Instant.parse(doc.getString("timestampIso")),
            facts,
            doc.getString("actualLabel")
        );
    }
}
