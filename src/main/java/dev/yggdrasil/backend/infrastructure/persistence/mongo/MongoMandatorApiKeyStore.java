package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import dev.yggdrasil.backend.domain.MandatorApiKey;
import dev.yggdrasil.backend.domain.MandatorApiKeyStore;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoMandatorApiKeyStore implements MandatorApiKeyStore {

    private final MongoCollection<Document> collection;

    public MongoMandatorApiKeyStore(MongoDatabase database) {
        this.collection = database.getCollection("mandator_api_keys");
        this.collection.createIndex(Indexes.ascending("keyHash"));
        this.collection.createIndex(Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.descending("createdAtIso")));
    }

    @Override
    public void insert(MandatorApiKey apiKey) {
        Document doc = new Document("_id", apiKey.id())
            .append("mandatorId", apiKey.mandatorId())
            .append("name", apiKey.name())
            .append("keyPrefix", apiKey.keyPrefix())
            .append("keyHash", apiKey.keyHash())
            .append("active", apiKey.active())
            .append("createdBy", apiKey.createdBy())
            .append("createdAtIso", apiKey.createdAt().toString())
            .append("expiresAtIso", apiKey.expiresAt() == null ? null : apiKey.expiresAt().toString())
            .append("lastUsedAtIso", apiKey.lastUsedAt() == null ? null : apiKey.lastUsedAt().toString());
        collection.insertOne(doc);
    }

    @Override
    public List<MandatorApiKey> findByMandator(String mandatorId) {
        List<MandatorApiKey> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.descending("createdAtIso"))) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public Optional<MandatorApiKey> findActiveByHash(String keyHash) {
        Document doc = collection.find(Filters.and(
            Filters.eq("keyHash", keyHash),
            Filters.eq("active", true)
        )).first();
        return doc == null ? Optional.empty() : Optional.of(toModel(doc));
    }

    @Override
    public boolean revoke(String mandatorId, String keyId) {
        return collection.updateOne(
            Filters.and(Filters.eq("_id", keyId), Filters.eq("mandatorId", mandatorId)),
            Updates.set("active", false)
        ).getModifiedCount() > 0;
    }

    @Override
    public void touchLastUsed(String keyId, Instant usedAt) {
        collection.updateOne(Filters.eq("_id", keyId), Updates.set("lastUsedAtIso", usedAt.toString()));
    }

    private MandatorApiKey toModel(Document doc) {
        String expiresIso = doc.getString("expiresAtIso");
        String lastUsedIso = doc.getString("lastUsedAtIso");
        return new MandatorApiKey(
            doc.getString("_id"),
            doc.getString("mandatorId"),
            doc.getString("name"),
            doc.getString("keyPrefix"),
            doc.getString("keyHash"),
            Boolean.TRUE.equals(doc.getBoolean("active")),
            doc.getString("createdBy"),
            Instant.parse(doc.getString("createdAtIso")),
            expiresIso == null ? null : Instant.parse(expiresIso),
            lastUsedIso == null ? null : Instant.parse(lastUsedIso)
        );
    }
}
