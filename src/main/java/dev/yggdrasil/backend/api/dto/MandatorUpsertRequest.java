package dev.yggdrasil.backend.api.dto;

/**
 * Payload for creating or updating a mandator (tenant), including its 4-eyes dual-control policy.
 */
public record MandatorUpsertRequest(
    String name,
    String description,
    boolean active,
    boolean dualControlEnabled
) {
}
