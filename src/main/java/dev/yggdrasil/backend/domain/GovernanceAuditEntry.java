package dev.yggdrasil.backend.domain;

import java.time.Instant;

/**
 * Immutable audit record tracking Champion/Challenger governance actions for a mandator.
 */
public record GovernanceAuditEntry(
    long id,
    String mandatorId,
    String action,
    String revisionId,
    String previousChampionId,
    String details,
    Instant createdAt
) {
}
