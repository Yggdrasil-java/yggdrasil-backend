package dev.yggdrasil.backend.infrastructure.configuration.properties;

/**
 * Security, OIDC/JWT verification, Mandator API Key, and dev-mode actor settings under {@code yggdrasil.security}.
 */
public record SecurityProperties(
    boolean enabled,
    String jwtIssuerUri,
    String jwtSecret,
    String rolesClaim,
    String apiKeyHeader,
    String devUsername
) {
    public SecurityProperties {
        rolesClaim = (rolesClaim == null || rolesClaim.isBlank()) ? "roles" : rolesClaim;
        apiKeyHeader = (apiKeyHeader == null || apiKeyHeader.isBlank()) ? "X-API-Key" : apiKeyHeader;
        devUsername = (devUsername == null || devUsername.isBlank()) ? "local-admin" : devUsername;
    }

    public static SecurityProperties defaults() {
        return new SecurityProperties(false, null, null, "roles", "X-API-Key", "local-admin");
    }
}
