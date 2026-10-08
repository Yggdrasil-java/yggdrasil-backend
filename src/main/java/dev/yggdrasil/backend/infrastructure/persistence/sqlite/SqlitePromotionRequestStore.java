package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.PromotionRequest;
import dev.yggdrasil.backend.domain.PromotionRequestStatus;
import dev.yggdrasil.backend.domain.PromotionRequestStore;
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
public class SqlitePromotionRequestStore implements PromotionRequestStore {

    private final JdbcClient jdbcClient;

    public SqlitePromotionRequestStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void insert(PromotionRequest request) {
        jdbcClient.sql("""
                INSERT INTO promotion_requests (
                    id, mandator_id, revision_id, model_key, status,
                    requested_by, requested_at_iso, request_comment,
                    reviewed_by, reviewed_at_iso, review_comment
                )
                VALUES (
                    :id, :mandatorId, :revisionId, :modelKey, :status,
                    :requestedBy, :requestedAtIso, :requestComment,
                    :reviewedBy, :reviewedAtIso, :reviewComment
                )
                """)
            .param("id", request.id())
            .param("mandatorId", request.mandatorId())
            .param("revisionId", request.revisionId())
            .param("modelKey", request.modelKey())
            .param("status", request.status().name())
            .param("requestedBy", request.requestedBy())
            .param("requestedAtIso", request.requestedAt().toString())
            .param("requestComment", request.requestComment())
            .param("reviewedBy", request.reviewedBy())
            .param("reviewedAtIso", request.reviewedAt() == null ? null : request.reviewedAt().toString())
            .param("reviewComment", request.reviewComment())
            .update();
    }

    @Override
    public void update(PromotionRequest request) {
        jdbcClient.sql("""
                UPDATE promotion_requests
                SET status = :status,
                    reviewed_by = :reviewedBy,
                    reviewed_at_iso = :reviewedAtIso,
                    review_comment = :reviewComment
                WHERE id = :id AND mandator_id = :mandatorId
                """)
            .param("status", request.status().name())
            .param("reviewedBy", request.reviewedBy())
            .param("reviewedAtIso", request.reviewedAt() == null ? null : request.reviewedAt().toString())
            .param("reviewComment", request.reviewComment())
            .param("id", request.id())
            .param("mandatorId", request.mandatorId())
            .update();
    }

    @Override
    public Optional<PromotionRequest> findPendingByRevision(String mandatorId, String revisionId) {
        return jdbcClient.sql("""
                SELECT id, mandator_id, revision_id, model_key, status,
                       requested_by, requested_at_iso, request_comment,
                       reviewed_by, reviewed_at_iso, review_comment
                FROM promotion_requests
                WHERE mandator_id = :mandatorId AND revision_id = :revisionId AND status = 'PENDING'
                ORDER BY requested_at_iso DESC
                LIMIT 1
                """)
            .param("mandatorId", mandatorId)
            .param("revisionId", revisionId)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public List<PromotionRequest> findByMandator(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return jdbcClient.sql("""
                SELECT id, mandator_id, revision_id, model_key, status,
                       requested_by, requested_at_iso, request_comment,
                       reviewed_by, reviewed_at_iso, review_comment
                FROM promotion_requests
                WHERE mandator_id = :mandatorId
                ORDER BY requested_at_iso DESC
                LIMIT :limit
                """)
            .param("mandatorId", mandatorId)
            .param("limit", safeLimit)
            .query((rs, rowNum) -> mapRow(rs))
            .list();
    }

    private PromotionRequest mapRow(ResultSet rs) throws SQLException {
        String reviewedIso = rs.getString("reviewed_at_iso");
        return new PromotionRequest(
            rs.getString("id"),
            rs.getString("mandator_id"),
            rs.getString("revision_id"),
            rs.getString("model_key"),
            PromotionRequestStatus.valueOf(rs.getString("status")),
            rs.getString("requested_by"),
            Instant.parse(rs.getString("requested_at_iso")),
            rs.getString("request_comment"),
            rs.getString("reviewed_by"),
            reviewedIso == null ? null : Instant.parse(reviewedIso),
            rs.getString("review_comment")
        );
    }
}
