package dev.yggdrasil.backend.api.dto;

/**
 * Request body to configure or update a Live Shadow Challenger deployment for a model key.
 */
public record ShadowDeploymentRequest(
    String modelKey,
    String challengerRevisionId,
    int samplingPercentage,
    boolean enabled
) {
}
