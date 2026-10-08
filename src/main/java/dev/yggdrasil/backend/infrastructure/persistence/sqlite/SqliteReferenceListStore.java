package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.ReferenceListStore;
import dev.yggdrasil.core.masterdata.ReferenceList;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteReferenceListStore implements ReferenceListStore {

    private static final String GLOBAL_SCOPE = "__GLOBAL__";
    private static final TypeReference<LinkedHashSet<String>> STRING_SET_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbcClient;
    private final ModelSerializer serializer;

    public SqliteReferenceListStore(JdbcClient jdbcClient, ModelSerializer serializer) {
        this.jdbcClient = jdbcClient;
        this.serializer = serializer;
    }

    @Override
    public List<ReferenceList> findAll() {
        return jdbcClient.sql("""
                SELECT mandator_id, name, description, case_insensitive, entries_json
                FROM reference_lists
                ORDER BY mandator_id ASC, name ASC
                """)
            .query((rs, rowNum) -> mapRow(
                rs.getString("mandator_id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getInt("case_insensitive") == 1,
                rs.getString("entries_json")
            ))
            .list();
    }

    @Override
    public List<ReferenceList> findByMandator(String mandatorId) {
        String scope = toScope(mandatorId);
        return jdbcClient.sql("""
                SELECT mandator_id, name, description, case_insensitive, entries_json
                FROM reference_lists
                WHERE mandator_id = :scope
                ORDER BY name ASC
                """)
            .param("scope", scope)
            .query((rs, rowNum) -> mapRow(
                rs.getString("mandator_id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getInt("case_insensitive") == 1,
                rs.getString("entries_json")
            ))
            .list();
    }

    @Override
    public Optional<ReferenceList> findByScopeAndName(String mandatorId, String listName) {
        String scope = toScope(mandatorId);
        return jdbcClient.sql("""
                SELECT mandator_id, name, description, case_insensitive, entries_json
                FROM reference_lists
                WHERE mandator_id = :scope AND name = :name
                """)
            .param("scope", scope)
            .param("name", listName)
            .query((rs, rowNum) -> mapRow(
                rs.getString("mandator_id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getInt("case_insensitive") == 1,
                rs.getString("entries_json")
            ))
            .optional();
    }

    @Override
    public ReferenceList upsert(ReferenceList list) {
        String scope = toScope(list.mandatorId());
        String id = scope + "::" + list.name();
        String now = Instant.now().toString();

        jdbcClient.sql("""
                INSERT INTO reference_lists (
                    id, mandator_id, name, description, case_insensitive, entries_json, updated_at
                )
                VALUES (
                    :id, :scope, :name, :description, :caseInsensitive, :entriesJson, :now
                )
                ON CONFLICT(mandator_id, name) DO UPDATE SET
                    description = excluded.description,
                    case_insensitive = excluded.case_insensitive,
                    entries_json = excluded.entries_json,
                    updated_at = excluded.updated_at
                """)
            .param("id", id)
            .param("scope", scope)
            .param("name", list.name())
            .param("description", list.description())
            .param("caseInsensitive", list.caseInsensitive() ? 1 : 0)
            .param("entriesJson", serializer.toJson(list.entries()))
            .param("now", now)
            .update();

        return new ReferenceList(
            list.name(),
            list.description(),
            GLOBAL_SCOPE.equals(scope) ? null : scope,
            list.caseInsensitive(),
            list.entries()
        );
    }

    @Override
    public boolean delete(String mandatorId, String listName) {
        int deleted = jdbcClient.sql("DELETE FROM reference_lists WHERE mandator_id = :scope AND name = :name")
            .param("scope", toScope(mandatorId))
            .param("name", listName)
            .update();
        return deleted > 0;
    }

    private ReferenceList mapRow(String rawScope, String name, String description, boolean caseInsensitive, String entriesJson) {
        Set<String> entries = serializer.jsonMapper().readValue(entriesJson, STRING_SET_TYPE);
        String mandatorId = GLOBAL_SCOPE.equals(rawScope) ? null : rawScope;
        return new ReferenceList(name, description, mandatorId, caseInsensitive, entries);
    }

    private String toScope(String mandatorId) {
        return (mandatorId == null || mandatorId.isBlank()) ? GLOBAL_SCOPE : mandatorId;
    }
}
