package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.ShadowDeployment;
import dev.yggdrasil.backend.domain.ShadowDeploymentStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteShadowDeploymentStore implements ShadowDeploymentStore {

    private final JdbcClient jdbcClient;

    public SqliteShadowDeploymentStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void upsert(ShadowDeployment deployment) {
        jdbcClient.sql("""
                INSERT INTO shadow_deployments (
                    id, mandator_id, model_key, challenger_revision_id,
                    sampling_percentage, enabled, updated_by, updated_at_iso
                )
                VALUES (
                    :id, :mandatorId, :modelKey, :challengerRevisionId,
                    :samplingPercentage, :enabled, :updatedBy, :updatedAtIso
                )
                ON CONFLICT(mandator_id, model_key) DO UPDATE SET
                    challenger_revision_id = excluded.challenger_revision_id,
                    sampling_percentage = excluded.sampling_percentage,
                    enabled = excluded.enabled,
                    updated_by = excluded.updated_by,
                    updated_at_iso = excluded.updated_at_iso
                """)
            .param("id", deployment.id())
            .param("mandatorId", deployment.mandatorId())
            .param("modelKey", deployment.modelKey())
            .param("challengerRevisionId", deployment.challengerRevisionId())
            .param("samplingPercentage", deployment.samplingPercentage())
            .param("enabled", deployment.enabled() ? 1 : 0)
            .param("updatedBy", deployment.updatedBy())
            .param("updatedAtIso", deployment.updatedAt().toString())
            .update();
    }

    @Override
    public Optional<ShadowDeployment> find(String mandatorId, String modelKey) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, model_key, challenger_revision_id,
                       sampling_percentage, enabled, updated_by, updated_at_iso
                FROM shadow_deployments
                WHERE mandator_id = :mandatorId AND model_key = :modelKey
                """)
            .param("mandatorId", mandatorId)
            .param("modelKey", modelKey)
            .query((rs, rowNum) -> new ShadowDeployment(
                rs.getString("id"),
                rs.getString("mandator_id"),
                rs.getString("model_key"),
                rs.getString("challenger_revision_id"),
                rs.getInt("sampling_percentage"),
                rs.getInt("enabled") == 1,
                rs.getString("updated_by"),
                Instant.parse(rs.getString("updated_at_iso"))
            ))
            .optional();
    }

    @Override
    public List<ShadowDeployment> findByMandator(String mandatorId) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, model_key, challenger_revision_id,
                       sampling_percentage, enabled, updated_by, updated_at_iso
                FROM shadow_deployments
                WHERE mandator_id = :mandatorId
                ORDER BY model_key ASC
                """)
            .param("mandatorId", mandatorId)
            .query((rs, rowNum) -> new ShadowDeployment(
                rs.getString("id"),
                rs.getString("mandator_id"),
                rs.getString("model_key"),
                rs.getString("challenger_revision_id"),
                rs.getInt("sampling_percentage"),
                rs.getInt("enabled") == 1,
                rs.getString("updated_by"),
                Instant.parse(rs.getString("updated_at_iso"))
            ))
            .list();
    }

    @Override
    public List<ShadowDeployment> findAllEnabled() {
        return jdbcClient.sql("""
                SELECT id, mandator_id, model_key, challenger_revision_id,
                       sampling_percentage, enabled, updated_by, updated_at_iso
                FROM shadow_deployments
                WHERE enabled = 1
                """)
            .query((rs, rowNum) -> new ShadowDeployment(
                rs.getString("id"),
                rs.getString("mandator_id"),
                rs.getString("model_key"),
                rs.getString("challenger_revision_id"),
                rs.getInt("sampling_percentage"),
                rs.getInt("enabled") == 1,
                rs.getString("updated_by"),
                Instant.parse(rs.getString("updated_at_iso"))
            ))
            .list();
    }

    @Override
    public boolean delete(String mandatorId, String modelKey) {
        int deleted = jdbcClient.sql("""
                DELETE FROM shadow_deployments
                WHERE mandator_id = :mandatorId AND model_key = :modelKey
                """)
            .param("mandatorId", mandatorId)
            .param("modelKey", modelKey)
            .update();
        return deleted > 0;
    }
}
