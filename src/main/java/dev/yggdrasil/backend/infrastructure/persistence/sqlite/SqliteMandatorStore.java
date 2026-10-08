package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.MandatorStore;
import dev.yggdrasil.core.model.Mandator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteMandatorStore implements MandatorStore {

    private final JdbcClient jdbcClient;

    public SqliteMandatorStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<Mandator> findAll() {
        return jdbcClient.sql("SELECT id, name, description, active, dual_control_enabled FROM mandators ORDER BY name ASC")
            .query((rs, rowNum) -> new Mandator(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getInt("active") == 1,
                rs.getInt("dual_control_enabled") == 1
            ))
            .list();
    }

    @Override
    public Optional<Mandator> findById(String id) {
        return jdbcClient.sql("SELECT id, name, description, active, dual_control_enabled FROM mandators WHERE id = :id")
            .param("id", id)
            .query((rs, rowNum) -> new Mandator(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getInt("active") == 1,
                rs.getInt("dual_control_enabled") == 1
            ))
            .optional();
    }

    @Override
    public boolean existsById(String id) {
        Integer count = jdbcClient.sql("SELECT COUNT(1) FROM mandators WHERE id = :id")
            .param("id", id)
            .query(Integer.class)
            .single();
        return count != null && count > 0;
    }

    @Override
    public void upsert(Mandator mandator) {
        String now = Instant.now().toString();
        jdbcClient.sql("""
                INSERT INTO mandators (id, name, description, active, dual_control_enabled, created_at, updated_at)
                VALUES (:id, :name, :description, :active, :dualControlEnabled, :now, :now)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    description = excluded.description,
                    active = excluded.active,
                    dual_control_enabled = excluded.dual_control_enabled,
                    updated_at = excluded.updated_at
                """)
            .param("id", mandator.id())
            .param("name", mandator.name())
            .param("description", mandator.description())
            .param("active", mandator.active() ? 1 : 0)
            .param("dualControlEnabled", mandator.dualControlEnabled() ? 1 : 0)
            .param("now", now)
            .update();
    }

    @Override
    public int deleteById(String id) {
        return jdbcClient.sql("DELETE FROM mandators WHERE id = :id")
            .param("id", id)
            .update();
    }
}
