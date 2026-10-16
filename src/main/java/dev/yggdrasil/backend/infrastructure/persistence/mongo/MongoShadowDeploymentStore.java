package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import dev.yggdrasil.backend.domain.ShadowDeployment;
import dev.yggdrasil.backend.domain.ShadowDeploymentStore;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoShadowDeploymentStore implements ShadowDeploymentStore {

    private final MongoCollection<Document> collection;

    public MongoShadowDeploymentStore(MongoDatabase database) {
        this.collection = database.getCollection("shadow_deployments");
    }

    @Override
    public void upsert(ShadowDeployment deployment) {
        Document doc = new Document("_id", deployment.id())
            .append("mandatorId", deployment.mandatorId())
            .append("modelKey", deployment.modelKey())
            .append("challengerRevisionId", deployment.challengerRevisionId())
            .append("samplingPercentage", deployment.samplingPercentage())
            .append("enabled", deployment.enabled())
            .append("updatedBy", deployment.updatedBy())
            .append("updatedAtIso", deployment.updatedAt().toString());
        collection.replaceOne(
            Filters.and(
                Filters.eq("mandatorId", deployment.mandatorId()),
                Filters.eq("modelKey", deployment.modelKey())
            ),
            doc,
            new ReplaceOptions().upsert(true)
        );
    }

    @Override
    public Optional<ShadowDeployment> find(String mandatorId, String modelKey) {
        Document doc = collection.find(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("modelKey", modelKey)
        )).first();
        return doc == null ? Optional.empty() : Optional.of(toModel(doc));
    }

    @Override
    public List<ShadowDeployment> findByMandator(String mandatorId) {
        List<ShadowDeployment> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.ascending("modelKey"))) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public List<ShadowDeployment> findAllEnabled() {
        List<ShadowDeployment> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("enabled", true))) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public boolean delete(String mandatorId, String modelKey) {
        return collection.deleteOne(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("modelKey", modelKey)
        )).getDeletedCount() > 0;
    }

    private ShadowDeployment toModel(Document doc) {
        return new ShadowDeployment(
            doc.getString("_id"),
            doc.getString("mandatorId"),
            doc.getString("modelKey"),
            doc.getString("challengerRevisionId"),
            doc.getInteger("samplingPercentage", 100),
            doc.getBoolean("enabled", true),
            doc.getString("updatedBy"),
            Instant.parse(doc.getString("updatedAtIso"))
        );
    }
}
