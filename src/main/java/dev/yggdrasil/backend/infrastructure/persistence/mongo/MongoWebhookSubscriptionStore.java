package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import dev.yggdrasil.backend.domain.WebhookSubscription;
import dev.yggdrasil.backend.domain.WebhookSubscriptionStore;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoWebhookSubscriptionStore implements WebhookSubscriptionStore {

    private final MongoCollection<Document> collection;

    public MongoWebhookSubscriptionStore(MongoDatabase database) {
        this.collection = database.getCollection("webhook_subscriptions");
    }

    @Override
    public void save(WebhookSubscription subscription) {
        Document doc = new Document("_id", subscription.id())
            .append("mandatorId", subscription.mandatorId())
            .append("name", subscription.name())
            .append("targetUrl", subscription.targetUrl())
            .append("signingSecret", subscription.signingSecret())
            .append("decisions", new ArrayList<>(subscription.decisions()))
            .append("enabled", subscription.enabled())
            .append("timeoutMillis", subscription.timeoutMillis())
            .append("maxRetries", subscription.maxRetries())
            .append("createdAtIso", subscription.createdAt().toString())
            .append("updatedAtIso", subscription.updatedAt().toString());
        collection.replaceOne(
            Filters.eq("_id", subscription.id()),
            doc,
            new ReplaceOptions().upsert(true)
        );
    }

    @Override
    public Optional<WebhookSubscription> findById(String mandatorId, String subscriptionId) {
        Document doc = collection.find(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("_id", subscriptionId)
        )).first();
        return doc == null ? Optional.empty() : Optional.of(toModel(doc));
    }

    @Override
    public List<WebhookSubscription> findByMandator(String mandatorId) {
        List<WebhookSubscription> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.descending("createdAtIso"))) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public List<WebhookSubscription> findEnabledByMandator(String mandatorId) {
        List<WebhookSubscription> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("enabled", true)
        ))) {
            results.add(toModel(doc));
        }
        return results;
    }

    @Override
    public boolean delete(String mandatorId, String subscriptionId) {
        return collection.deleteOne(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("_id", subscriptionId)
        )).getDeletedCount() > 0;
    }

    private WebhookSubscription toModel(Document doc) {
        List<String> list = doc.getList("decisions", String.class);
        Set<String> decisions = list == null ? Set.of() : new LinkedHashSet<>(list);
        return new WebhookSubscription(
            doc.getString("_id"),
            doc.getString("mandatorId"),
            doc.getString("name"),
            doc.getString("targetUrl"),
            doc.getString("signingSecret"),
            decisions,
            doc.getBoolean("enabled", true),
            doc.getInteger("timeoutMillis", 3_000),
            doc.getInteger("maxRetries", 5),
            Instant.parse(doc.getString("createdAtIso")),
            Instant.parse(doc.getString("updatedAtIso"))
        );
    }
}
