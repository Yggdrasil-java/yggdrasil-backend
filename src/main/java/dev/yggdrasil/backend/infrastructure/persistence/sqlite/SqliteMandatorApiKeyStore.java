package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.MandatorApiKey;
import dev.yggdrasil.backend.domain.MandatorApiKeyStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteMandatorApiKeyStore implements MandatorApiKeyStore {

    private final JdbcClient jdbcClient;

    public SqliteMandatorApiKeyStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void insert(MandatorApiKey apiKey) {
        jdbcClient.sql("""
                INSERT INTO mandator_api_keys (
                    id, mandator_id, name, key_prefix, key_hash, active,
                    created_by, created_at_iso, expires_at_iso, last_used_at_iso
                )
                VALUES (
                    :id, :mandatorId, :name, :keyPrefix, :keyHash, :active,
                    :createdBy, :createdAtIso, :expiresAtIso, :lastUsedAtIso
                )
                """)
            .param("id", apiKey.id())
            .param("mandatorId", apiKey.mandatorId())
            .param("name", apiKey.name())
            .param("keyPrefix", apiKey.keyPrefix())
            .param("keyHash", apiKey.keyHash())
            .param("active", apiKey.active() ? 1 : 0)
            .param("createdBy", apiKey.createdBy())
            .param("createdAtIso", apiKey.createdAt().toString())
            .param("expiresAtIso", apiKey.expiresAt() == null ? null : apiKey.expiresAt().toString())
            .param("lastUsedAtIso", apiKey.lastUsedAt() == null ? null : apiKey.lastUsedAt().toString())
            .update();
    }

    @Override
    public List<MandatorApiKey> findByMandator(String mandatorId) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, name, key_prefix, key_hash, active,
                       created_by, created_at_iso, expires_at_iso, last_used_at_iso
                FROM mandator_api_keys
                WHERE mandator_id = :mandatorId
                ORDER BY created_at_iso DESC
                """)
            .param("mandatorId", mandatorId)
            .query((rs, rowNum) -> mapRow(rs))
            .list();
    }

    @Override
    public Optional<MandatorApiKey> findActiveByHash(String keyHash) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, name, key_prefix, key_hash, active,
                       created_by, created_at_iso, expires_at_iso, last_used_at_iso
                FROM mandator_api_keys
                WHERE key_hash = :keyHash AND active = 1
                """)
            .param("keyHash", keyHash)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public boolean revoke(String mandatorId, String keyId) {
        int updated = jdbcClient.sql("""
                UPDATE mandator_api_keys
                SET active = 0
                WHERE id = :id AND mandator_id = :mandatorId
                """)
            .param("id", keyId)
            .param("mandatorId", mandatorId)
            .update();
        return updated > 0;
    }

    @Override
    public void touchLastUsed(String keyId, Instant usedAt) {
        jdbcClient.sql("UPDATE mandator_api_keys SET last_used_at_iso = :usedAt WHERE id = :id")
            .param("usedAt", usedAt.toString())
            .param("id", keyId)
            .update();
    }

    private MandatorApiKey mapRow(ResultSet rs) throws SQLException {
        String expiresIso = rs.getString("expires_at_iso");
        String lastUsedIso = rs.getString("last_used_at_iso");
        return new MandatorApiKey(
            rs.getString("id"),
            rs.getString("mandator_id"),
            rs.getString("name"),
            rs.getString("key_prefix"),
            rs.getString("key_hash"),
            rs.getInt("active") == 1,
            rs.getString("created_by"),
            Instant.parse(rs.getString("created_at_iso")),
            expiresIso == null ? null : Instant.parse(expiresIso),
            lastUsedIso == null ? null : Instant.parse(lastUsedIso)
        );
    }
}
