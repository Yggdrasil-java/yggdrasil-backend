package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import dev.yggdrasil.backend.domain.MandatorStore;
import dev.yggdrasil.core.model.Mandator;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoMandatorStore implements MandatorStore {

    private final MongoCollection<Document> collection;

    public MongoMandatorStore(MongoDatabase database) {
        this.collection = database.getCollection("mandators");
    }

    @Override
    public List<Mandator> findAll() {
        List<Mandator> results = new ArrayList<>();
        for (Document doc : collection.find().sort(Sorts.ascending("name"))) {
            results.add(toMandator(doc));
        }
        return results;
    }

    @Override
    public Optional<Mandator> findById(String id) {
        Document doc = collection.find(Filters.eq("_id", id)).first();
        return doc == null ? Optional.empty() : Optional.of(toMandator(doc));
    }

    @Override
    public boolean existsById(String id) {
        return collection.countDocuments(Filters.eq("_id", id)) > 0;
    }

    @Override
    public void upsert(Mandator mandator) {
        String now = Instant.now().toString();
        Document doc = new Document("_id", mandator.id())
            .append("name", mandator.name())
            .append("description", mandator.description())
            .append("active", mandator.active())
            .append("dualControlEnabled", mandator.dualControlEnabled())
            .append("updatedAt", now);
        collection.replaceOne(Filters.eq("_id", mandator.id()), doc, new ReplaceOptions().upsert(true));
    }

    @Override
    public int deleteById(String id) {
        return (int) collection.deleteOne(Filters.eq("_id", id)).getDeletedCount();
    }

    private Mandator toMandator(Document doc) {
        return new Mandator(
            doc.getString("_id"),
            doc.getString("name"),
            doc.getString("description"),
            Boolean.TRUE.equals(doc.getBoolean("active")),
            Boolean.TRUE.equals(doc.getBoolean("dualControlEnabled"))
        );
    }
}
