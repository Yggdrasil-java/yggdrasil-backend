package dev.yggdrasil.backend.domain;

import java.time.Instant;

/**
 * Tracks a 4-eyes dual-control request to promote a {@code CHALLENGER} revision to {@code CHAMPION}.
 */
public record PromotionRequest(
    String id,
    String mandatorId,
    String revisionId,
    String modelKey,
    PromotionRequestStatus status,
    String requestedBy,
    Instant requestedAt,
    String requestComment,
    String reviewedBy,
    Instant reviewedAt,
    String reviewComment
) {
}
