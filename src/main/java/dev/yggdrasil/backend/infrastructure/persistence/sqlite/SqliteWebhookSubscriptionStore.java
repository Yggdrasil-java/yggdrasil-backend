package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.WebhookSubscription;
import dev.yggdrasil.backend.domain.WebhookSubscriptionStore;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteWebhookSubscriptionStore implements WebhookSubscriptionStore {

    private static final TypeReference<Set<String>> STRING_SET_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbcClient;
    private final ModelSerializer serializer;

    public SqliteWebhookSubscriptionStore(JdbcClient jdbcClient, ModelSerializer serializer) {
        this.jdbcClient = jdbcClient;
        this.serializer = serializer;
    }

    @Override
    public void save(WebhookSubscription subscription) {
        jdbcClient.sql("""
                INSERT INTO webhook_subscriptions (
                    id, mandator_id, name, target_url, signing_secret,
                    decisions_json, enabled, timeout_millis, max_retries,
                    created_at_iso, updated_at_iso
                )
                VALUES (
                    :id, :mandatorId, :name, :targetUrl, :signingSecret,
                    :decisionsJson, :enabled, :timeoutMillis, :maxRetries,
                    :createdAtIso, :updatedAtIso
                )
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    target_url = excluded.target_url,
                    signing_secret = excluded.signing_secret,
                    decisions_json = excluded.decisions_json,
                    enabled = excluded.enabled,
                    timeout_millis = excluded.timeout_millis,
                    max_retries = excluded.max_retries,
                    updated_at_iso = excluded.updated_at_iso
                """)
            .param("id", subscription.id())
            .param("mandatorId", subscription.mandatorId())
            .param("name", subscription.name())
            .param("targetUrl", subscription.targetUrl())
            .param("signingSecret", subscription.signingSecret())
            .param("decisionsJson", serializer.toJson(subscription.decisions()))
            .param("enabled", subscription.enabled() ? 1 : 0)
            .param("timeoutMillis", subscription.timeoutMillis())
            .param("maxRetries", subscription.maxRetries())
            .param("createdAtIso", subscription.createdAt().toString())
            .param("updatedAtIso", subscription.updatedAt().toString())
            .update();
    }

    @Override
    public Optional<WebhookSubscription> findById(String mandatorId, String subscriptionId) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, name, target_url, signing_secret,
                       decisions_json, enabled, timeout_millis, max_retries,
                       created_at_iso, updated_at_iso
                FROM webhook_subscriptions
                WHERE mandator_id = :mandatorId AND id = :id
                """)
            .param("mandatorId", mandatorId)
            .param("id", subscriptionId)
            .query((rs, rowNum) -> mapRow(
                rs.getString("id"),
                rs.getString("mandator_id"),
                rs.getString("name"),
                rs.getString("target_url"),
                rs.getString("signing_secret"),
                rs.getString("decisions_json"),
                rs.getInt("enabled") == 1,
                rs.getInt("timeout_millis"),
                rs.getInt("max_retries"),
                rs.getString("created_at_iso"),
                rs.getString("updated_at_iso")
            ))
            .optional();
    }

    @Override
    public List<WebhookSubscription> findByMandator(String mandatorId) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, name, target_url, signing_secret,
                       decisions_json, enabled, timeout_millis, max_retries,
                       created_at_iso, updated_at_iso
                FROM webhook_subscriptions
                WHERE mandator_id = :mandatorId
                ORDER BY created_at_iso DESC
                """)
            .param("mandatorId", mandatorId)
            .query((rs, rowNum) -> mapRow(
                rs.getString("id"),
                rs.getString("mandator_id"),
                rs.getString("name"),
                rs.getString("target_url"),
                rs.getString("signing_secret"),
                rs.getString("decisions_json"),
                rs.getInt("enabled") == 1,
                rs.getInt("timeout_millis"),
                rs.getInt("max_retries"),
                rs.getString("created_at_iso"),
                rs.getString("updated_at_iso")
            ))
            .list();
    }

    @Override
    public List<WebhookSubscription> findEnabledByMandator(String mandatorId) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, name, target_url, signing_secret,
                       decisions_json, enabled, timeout_millis, max_retries,
                       created_at_iso, updated_at_iso
                FROM webhook_subscriptions
                WHERE mandator_id = :mandatorId AND enabled = 1
                """)
            .param("mandatorId", mandatorId)
            .query((rs, rowNum) -> mapRow(
                rs.getString("id"),
                rs.getString("mandator_id"),
                rs.getString("name"),
                rs.getString("target_url"),
                rs.getString("signing_secret"),
                rs.getString("decisions_json"),
                rs.getInt("enabled") == 1,
                rs.getInt("timeout_millis"),
                rs.getInt("max_retries"),
                rs.getString("created_at_iso"),
                rs.getString("updated_at_iso")
            ))
            .list();
    }

    @Override
    public boolean delete(String mandatorId, String subscriptionId) {
        int deleted = jdbcClient.sql("""
                DELETE FROM webhook_subscriptions
                WHERE mandator_id = :mandatorId AND id = :id
                """)
            .param("mandatorId", mandatorId)
            .param("id", subscriptionId)
            .update();
        return deleted > 0;
    }

    private WebhookSubscription mapRow(
        String id,
        String mandatorId,
        String name,
        String targetUrl,
        String signingSecret,
        String decisionsJson,
        boolean enabled,
        int timeoutMillis,
        int maxRetries,
        String createdAtIso,
        String updatedAtIso
    ) {
        Set<String> decisions = (decisionsJson == null || decisionsJson.isBlank())
            ? Set.of()
            : serializer.jsonMapper().readValue(decisionsJson, STRING_SET_TYPE);
        return new WebhookSubscription(
            id,
            mandatorId,
            name,
            targetUrl,
            signingSecret,
            decisions,
            enabled,
            timeoutMillis,
            maxRetries,
            Instant.parse(createdAtIso),
            Instant.parse(updatedAtIso)
        );
    }
}
