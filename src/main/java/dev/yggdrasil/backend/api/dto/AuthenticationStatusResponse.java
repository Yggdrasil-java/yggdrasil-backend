package dev.yggdrasil.backend.api.dto;

public record AuthenticationStatusResponse(
    boolean hasAccounts,
    boolean securityEnabled
) {
}
