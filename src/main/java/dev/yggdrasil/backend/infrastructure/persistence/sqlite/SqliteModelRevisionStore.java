package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.GovernanceAuditEntry;
import dev.yggdrasil.backend.domain.ModelRevisionStore;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteModelRevisionStore implements ModelRevisionStore {

    private final JdbcClient jdbcClient;
    private final ModelSerializer serializer;

    public SqliteModelRevisionStore(JdbcClient jdbcClient, ModelSerializer serializer) {
        this.jdbcClient = jdbcClient;
        this.serializer = serializer;
    }

    @Override
    public Optional<ModelRevision> findById(String revisionId) {
        return jdbcClient.sql("SELECT definition_json FROM model_revisions WHERE id = :id")
            .param("id", revisionId)
            .query(String.class)
            .optional()
            .map(serializer::revisionFromJson);
    }

    @Override
    public List<ModelRevision> findByMandator(String mandatorId) {
        return jdbcClient.sql("""
                SELECT definition_json
                FROM model_revisions
                WHERE mandator_id = :mandatorId
                ORDER BY model_key ASC, version DESC
                """)
            .param("mandatorId", mandatorId)
            .query(String.class)
            .list()
            .stream()
            .map(serializer::revisionFromJson)
            .toList();
    }

    @Override
    public List<ModelRevision> findByMandatorAndKey(String mandatorId, String modelKey) {
        return jdbcClient.sql("""
                SELECT definition_json
                FROM model_revisions
                WHERE mandator_id = :mandatorId AND model_key = :modelKey
                ORDER BY version DESC
                """)
            .param("mandatorId", mandatorId)
            .param("modelKey", modelKey)
            .query(String.class)
            .list()
            .stream()
            .map(serializer::revisionFromJson)
            .toList();
    }

    @Override
    public Optional<ModelRevision> findChampion(String mandatorId, String modelKey) {
        return jdbcClient.sql("""
                SELECT definition_json
                FROM model_revisions
                WHERE mandator_id = :mandatorId AND model_key = :modelKey AND status = :status
                ORDER BY version DESC
                LIMIT 1
                """)
            .param("mandatorId", mandatorId)
            .param("modelKey", modelKey)
            .param("status", RevisionStatus.CHAMPION.name())
            .query(String.class)
            .optional()
            .map(serializer::revisionFromJson);
    }

    @Override
    public List<ModelRevision> findAllChampions() {
        return jdbcClient.sql("SELECT definition_json FROM model_revisions WHERE status = :status")
            .param("status", RevisionStatus.CHAMPION.name())
            .query(String.class)
            .list()
            .stream()
            .map(serializer::revisionFromJson)
            .toList();
    }

    @Override
    public int nextVersion(String mandatorId, String modelKey) {
        Integer maxVersion = jdbcClient.sql("""
                SELECT COALESCE(MAX(version), 0)
                FROM model_revisions
                WHERE mandator_id = :mandatorId AND model_key = :modelKey
                """)
            .param("mandatorId", mandatorId)
            .param("modelKey", modelKey)
            .query(Integer.class)
            .single();
        return (maxVersion == null ? 0 : maxVersion) + 1;
    }

    @Override
    public void insert(ModelRevision revision) {
        String now = Instant.now().toString();
        jdbcClient.sql("""
                INSERT INTO model_revisions (
                    id, mandator_id, model_key, name, version, status, definition_json, created_at, updated_at
                )
                VALUES (
                    :id, :mandatorId, :modelKey, :name, :version, :status, :definitionJson, :now, :now
                )
                """)
            .param("id", revision.id())
            .param("mandatorId", revision.mandatorId())
            .param("modelKey", revision.key())
            .param("name", revision.name())
            .param("version", revision.version())
            .param("status", revision.status().name())
            .param("definitionJson", serializer.toJson(revision))
            .param("now", now)
            .update();
    }

    @Override
    public void update(ModelRevision revision) {
        jdbcClient.sql("""
                UPDATE model_revisions
                SET name = :name, status = :status, definition_json = :definitionJson, updated_at = :now
                WHERE id = :id
                """)
            .param("id", revision.id())
            .param("name", revision.name())
            .param("status", revision.status().name())
            .param("definitionJson", serializer.toJson(revision))
            .param("now", Instant.now().toString())
            .update();
    }

    @Override
    public void recordGovernanceAudit(
        String mandatorId,
        String action,
        String revisionId,
        String previousChampionId,
        String details
    ) {
        jdbcClient.sql("""
                INSERT INTO governance_audit (
                    mandator_id, action, revision_id, previous_champion_id, details, created_at_iso
                )
                VALUES (:mandatorId, :action, :revisionId, :previousChampionId, :details, :now)
                """)
            .param("mandatorId", mandatorId)
            .param("action", action)
            .param("revisionId", revisionId)
            .param("previousChampionId", previousChampionId)
            .param("details", details)
            .param("now", Instant.now().toString())
            .update();
    }

    @Override
    public List<GovernanceAuditEntry> findGovernanceAudit(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbcClient.sql("""
                SELECT id, mandator_id, action, revision_id, previous_champion_id, details, created_at_iso
                FROM governance_audit
                WHERE mandator_id = :mandatorId
                ORDER BY id DESC
                LIMIT :limit
                """)
            .param("mandatorId", mandatorId)
            .param("limit", safeLimit)
            .query((rs, rowNum) -> new GovernanceAuditEntry(
                rs.getLong("id"),
                rs.getString("mandator_id"),
                rs.getString("action"),
                rs.getString("revision_id"),
                rs.getString("previous_champion_id"),
                rs.getString("details"),
                Instant.parse(rs.getString("created_at_iso"))
            ))
            .list();
    }
}
