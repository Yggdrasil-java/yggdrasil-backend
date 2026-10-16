package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import dev.yggdrasil.backend.domain.PromotionRequest;
import dev.yggdrasil.backend.domain.PromotionRequestStatus;
import dev.yggdrasil.backend.domain.PromotionRequestStore;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoPromotionRequestStore implements PromotionRequestStore {

    private final MongoCollection<Document> collection;

    public MongoPromotionRequestStore(MongoDatabase database) {
        this.collection = database.getCollection("promotion_requests");
        this.collection.createIndex(Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.descending("requestedAtIso")));
    }

    @Override
    public void insert(PromotionRequest request) {
        Document doc = new Document("_id", request.id())
            .append("mandatorId", request.mandatorId())
            .append("revisionId", request.revisionId())
            .append("modelKey", request.modelKey())
            .append("status", request.status().name())
            .append("requestedBy", request.requestedBy())
            .append("requestedAtIso", request.requestedAt().toString())
            .append("requestComment", request.requestComment())
            .append("reviewedBy", request.reviewedBy())
            .append("reviewedAtIso", request.reviewedAt() == null ? null : request.reviewedAt().toString())
            .append("reviewComment", request.reviewComment());
        collection.insertOne(doc);
    }

    @Override
    public void update(PromotionRequest request) {
        collection.updateOne(
            Filters.and(Filters.eq("_id", request.id()), Filters.eq("mandatorId", request.mandatorId())),
            Updates.combine(
                Updates.set("status", request.status().name()),
                Updates.set("reviewedBy", request.reviewedBy()),
                Updates.set("reviewedAtIso", request.reviewedAt() == null ? null : request.reviewedAt().toString()),
                Updates.set("reviewComment", request.reviewComment())
            )
        );
    }

    @Override
    public Optional<PromotionRequest> findPendingByRevision(String mandatorId, String revisionId) {
        Document doc = collection.find(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("revisionId", revisionId),
            Filters.eq("status", PromotionRequestStatus.PENDING.name())
        )).sort(Sorts.descending("requestedAtIso")).first();
        return doc == null ? Optional.empty() : Optional.of(toModel(doc));
    }

    @Override
    public List<PromotionRequest> findByMandator(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        List<PromotionRequest> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.descending("requestedAtIso"))
            .limit(safeLimit)) {
            results.add(toModel(doc));
        }
        return results;
    }

    private PromotionRequest toModel(Document doc) {
        String reviewedIso = doc.getString("reviewedAtIso");
        return new PromotionRequest(
            doc.getString("_id"),
            doc.getString("mandatorId"),
            doc.getString("revisionId"),
            doc.getString("modelKey"),
            PromotionRequestStatus.valueOf(doc.getString("status")),
            doc.getString("requestedBy"),
            Instant.parse(doc.getString("requestedAtIso")),
            doc.getString("requestComment"),
            doc.getString("reviewedBy"),
            reviewedIso == null ? null : Instant.parse(reviewedIso),
            doc.getString("reviewComment")
        );
    }
}
