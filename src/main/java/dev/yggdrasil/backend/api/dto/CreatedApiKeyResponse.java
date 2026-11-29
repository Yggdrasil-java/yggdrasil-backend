package dev.yggdrasil.backend.api.dto;

/**
 * Response returned once upon creating a new Mandator API key, including the one-time raw secret.
 */
public record CreatedApiKeyResponse(
    ApiKeySummaryResponse apiKey,
    String rawApiKey
) {
}
