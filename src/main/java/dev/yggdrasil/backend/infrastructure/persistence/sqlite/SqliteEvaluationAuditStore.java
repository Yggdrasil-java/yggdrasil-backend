package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.EvaluationAuditDetail;
import dev.yggdrasil.backend.domain.EvaluationAuditEntry;
import dev.yggdrasil.backend.domain.EvaluationAuditStore;
import dev.yggdrasil.backend.domain.EvaluationAuditWriteItem;
import dev.yggdrasil.backend.domain.MandatorDecisionSummary;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteEvaluationAuditStore implements EvaluationAuditStore {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private static final String INSERT_AUDIT_SQL = """
            INSERT INTO evaluation_audit (
                event_id, mandator_id, revision_id, revision_key, revision_version,
                decision, score, reason_codes_json, duration_micros, evaluated_at_iso,
                evaluation_result_json
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcClient jdbcClient;
    private final JdbcTemplate jdbcTemplate;
    private final ModelSerializer serializer;

    public SqliteEvaluationAuditStore(JdbcClient jdbcClient, JdbcTemplate jdbcTemplate, ModelSerializer serializer) {
        this.jdbcClient = jdbcClient;
        this.jdbcTemplate = jdbcTemplate;
        this.serializer = serializer;
    }

    @Override
    public void record(EvaluationResult result, boolean includeTrace) {
        String traceJson = includeTrace ? serializer.toJson(result) : null;
        jdbcTemplate.update(
            INSERT_AUDIT_SQL,
            result.eventId(),
            result.mandatorId(),
            result.revisionId(),
            result.revisionKey(),
            result.revisionVersion(),
            result.decision(),
            result.score(),
            serializer.toJson(result.reasonCodes()),
            result.totalDurationMicros(),
            Instant.now().toString(),
            traceJson
        );
    }

    @Override
    @Transactional
    public void recordBatch(List<EvaluationAuditWriteItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        String evaluatedAt = Instant.now().toString();
        jdbcTemplate.batchUpdate(INSERT_AUDIT_SQL, items, 200, (ps, item) -> {
            EvaluationResult result = item.result();
            ps.setString(1, result.eventId());
            ps.setString(2, result.mandatorId());
            ps.setString(3, result.revisionId());
            ps.setString(4, result.revisionKey());
            ps.setInt(5, result.revisionVersion());
            ps.setString(6, result.decision());
            ps.setDouble(7, result.score());
            ps.setString(8, serializer.toJson(result.reasonCodes()));
            ps.setLong(9, result.totalDurationMicros());
            ps.setString(10, evaluatedAt);
            ps.setString(11, item.includeTrace() ? serializer.toJson(result) : null);
        });
    }

    @Override
    public List<EvaluationAuditEntry> findRecent(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbcClient.sql("""
                SELECT id, event_id, mandator_id, revision_id, revision_key, revision_version,
                       decision, score, reason_codes_json, duration_micros, evaluated_at_iso,
                       CASE WHEN evaluation_result_json IS NOT NULL THEN 1 ELSE 0 END AS has_trace
                FROM evaluation_audit
                WHERE mandator_id = :mandatorId
                ORDER BY id DESC
                LIMIT :limit
                """)
            .param("mandatorId", mandatorId)
            .param("limit", safeLimit)
            .query((rs, rowNum) -> new EvaluationAuditEntry(
                rs.getLong("id"),
                rs.getString("event_id"),
                rs.getString("mandator_id"),
                rs.getString("revision_id"),
                rs.getString("revision_key"),
                rs.getInt("revision_version"),
                rs.getString("decision"),
                rs.getDouble("score"),
                serializer.jsonMapper().readValue(rs.getString("reason_codes_json"), STRING_LIST_TYPE),
                rs.getLong("duration_micros"),
                Instant.parse(rs.getString("evaluated_at_iso")),
                rs.getInt("has_trace") == 1
            ))
            .list();
    }

    @Override
    public Optional<EvaluationAuditDetail> findDetailById(String mandatorId, long auditId) {
        return jdbcClient.sql("""
                SELECT id, event_id, mandator_id, revision_id, revision_key, revision_version,
                       decision, score, reason_codes_json, duration_micros, evaluated_at_iso,
                       evaluation_result_json
                FROM evaluation_audit
                WHERE mandator_id = :mandatorId AND id = :auditId
                """)
            .param("mandatorId", mandatorId)
            .param("auditId", auditId)
            .query((rs, rowNum) -> {
                String resultJson = rs.getString("evaluation_result_json");
                EvaluationAuditEntry entry = new EvaluationAuditEntry(
                    rs.getLong("id"),
                    rs.getString("event_id"),
                    rs.getString("mandator_id"),
                    rs.getString("revision_id"),
                    rs.getString("revision_key"),
                    rs.getInt("revision_version"),
                    rs.getString("decision"),
                    rs.getDouble("score"),
                    serializer.jsonMapper().readValue(rs.getString("reason_codes_json"), STRING_LIST_TYPE),
                    rs.getLong("duration_micros"),
                    Instant.parse(rs.getString("evaluated_at_iso")),
                    resultJson != null && !resultJson.isBlank()
                );
                EvaluationResult evaluationResult = (resultJson == null || resultJson.isBlank())
                    ? null
                    : serializer.jsonMapper().readValue(resultJson, EvaluationResult.class);
                return new EvaluationAuditDetail(entry, evaluationResult);
            })
            .optional();
    }

    @Override
    public MandatorDecisionSummary summarizeByMandator(String mandatorId) {
        Map<String, Long> decisionCounts = new LinkedHashMap<>();
        long[] totals = new long[]{0L};
        double[] weightedLatencySum = new double[]{0.0};

        jdbcClient.sql("""
                SELECT COALESCE(decision, '<NONE>') AS decision_key,
                       COUNT(1) AS decision_count,
                       AVG(duration_micros) AS average_duration_micros
                FROM evaluation_audit
                WHERE mandator_id = :mandatorId
                GROUP BY decision_key
                ORDER BY decision_count DESC
                """)
            .param("mandatorId", mandatorId)
            .query(rs -> {
                String decision = rs.getString("decision_key");
                long count = rs.getLong("decision_count");
                double avgLatency = rs.getDouble("average_duration_micros");
                decisionCounts.put(decision, count);
                totals[0] += count;
                weightedLatencySum[0] += avgLatency * count;
            });

        double overallAvgLatency = totals[0] == 0 ? 0.0 : weightedLatencySum[0] / totals[0];
        return new MandatorDecisionSummary(mandatorId, totals[0], overallAvgLatency, decisionCounts);
    }
}
