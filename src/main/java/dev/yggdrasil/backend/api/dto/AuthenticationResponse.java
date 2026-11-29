package dev.yggdrasil.backend.api.dto;

public record AuthenticationResponse(
    String accessToken,
    String tokenType,
    long expiresInSeconds,
    UserAccountResponse account
) {
}
