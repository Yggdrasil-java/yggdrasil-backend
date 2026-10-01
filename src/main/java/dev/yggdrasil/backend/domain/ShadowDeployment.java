package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Configuration binding a {@code CHALLENGER} revision to run asynchronously in shadow mode
 * alongside the active {@code CHAMPION} for a given {@code (mandatorId, modelKey)}.
 */
public record ShadowDeployment(
    String id,
    String mandatorId,
    String modelKey,
    String challengerRevisionId,
    int samplingPercentage,
    boolean enabled,
    String updatedBy,
    Instant updatedAt
) {
    public ShadowDeployment {
        Objects.requireNonNull(mandatorId, "mandatorId must not be null");
        Objects.requireNonNull(modelKey, "modelKey must not be null");
        Objects.requireNonNull(challengerRevisionId, "challengerRevisionId must not be null");
        id = (id == null || id.isBlank()) ? keyOf(mandatorId, modelKey) : id;
        samplingPercentage = Math.max(1, Math.min(100, samplingPercentage));
        updatedBy = (updatedBy == null || updatedBy.isBlank()) ? "system" : updatedBy;
        updatedAt = updatedAt == null ? Instant.now() : updatedAt;
    }

    public static String keyOf(String mandatorId, String modelKey) {
        return mandatorId + "::" + modelKey;
    }
}
