package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Activated when {@code yggdrasil.storage.database=MONGODB}.
 * Initializes the synchronous MongoDB client and ensures compound indexes exist on startup.
 */
@Configuration
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoDatabaseConfiguration {

    @Bean(destroyMethod = "close")
    public MongoClient mongoClient(YggdrasilProperties properties) {
        return MongoClients.create(properties.database().mongodb().uri());
    }

    @Bean
    public MongoDatabase mongoDatabase(MongoClient mongoClient, YggdrasilProperties properties) {
        MongoDatabase database = mongoClient.getDatabase(properties.database().mongodb().database());
        ensureIndexes(database);
        return database;
    }

    private void ensureIndexes(MongoDatabase database) {
        database.getCollection("model_revisions").createIndex(
            Indexes.compoundIndex(
                Indexes.ascending("mandatorId"),
                Indexes.ascending("modelKey"),
                Indexes.descending("version")
            ),
            new IndexOptions().unique(true)
        );
        database.getCollection("model_revisions").createIndex(
            Indexes.compoundIndex(
                Indexes.ascending("mandatorId"),
                Indexes.ascending("modelKey"),
                Indexes.ascending("status"),
                Indexes.descending("version")
            )
        );
        database.getCollection("reference_lists").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.ascending("name")),
            new IndexOptions().unique(true)
        );
        database.getCollection("events").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.descending("timestampEpochMillis"))
        );
        database.getCollection("events").createIndex(
            Indexes.compoundIndex(
                Indexes.ascending("mandatorId"),
                Indexes.ascending("actualLabel"),
                Indexes.descending("timestampEpochMillis")
            )
        );
        database.getCollection("evaluation_audit").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.descending("evaluatedAtEpochMillis"))
        );
        database.getCollection("governance_audit").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.descending("createdAtEpochMillis"))
        );
        database.getCollection("shadow_deployments").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.ascending("modelKey")),
            new IndexOptions().unique(true)
        );
        database.getCollection("webhook_subscriptions").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.ascending("enabled"))
        );
        database.getCollection("webhook_outbox").createIndex(
            Indexes.compoundIndex(Indexes.ascending("status"), Indexes.ascending("nextAttemptEpochMillis"))
        );
        database.getCollection("webhook_outbox").createIndex(
            Indexes.compoundIndex(Indexes.ascending("mandatorId"), Indexes.descending("_id"))
        );
    }
}
