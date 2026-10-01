package dev.yggdrasil.backend.domain;

import java.util.Set;

/**
 * Represents the authenticated caller for the current HTTP request — either a human/service
 * principal authenticated via OIDC/JWT (with RBAC roles), a mandator-scoped runtime API Key,
 * or a local dev actor when {@code yggdrasil.security.enabled=false}.
 */
public record AuthenticatedPrincipal(
    String username,
    Set<YggdrasilRole> roles,
    String scopedMandatorId,
    String apiKeyId,
    boolean apiKeyAuthenticated
) {
    public AuthenticatedPrincipal {
        username = (username == null || username.isBlank()) ? "anonymous" : username;
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    public boolean hasRole(YggdrasilRole role) {
        return roles.contains(role) || roles.contains(YggdrasilRole.ADMIN);
    }

    public boolean hasAnyRole(YggdrasilRole... allowed) {
        if (roles.contains(YggdrasilRole.ADMIN)) {
            return true;
        }
        for (YggdrasilRole role : allowed) {
            if (roles.contains(role)) {
                return true;
            }
        }
        return false;
    }

    public boolean canEvaluateMandator(String mandatorId) {
        if (apiKeyAuthenticated) {
            return scopedMandatorId != null && scopedMandatorId.equals(mandatorId);
        }
        return hasAnyRole(YggdrasilRole.AUTHOR, YggdrasilRole.APPROVER, YggdrasilRole.ADMIN);
    }
}
