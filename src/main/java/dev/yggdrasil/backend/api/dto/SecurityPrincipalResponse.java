package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.domain.YggdrasilRole;

import java.util.Set;

/**
 * Current caller identity, environment, and security mode returned by {@code GET /api/v1/security/me}.
 */
public record SecurityPrincipalResponse(
    boolean securityEnabled,
    boolean authenticated,
    String username,
    Set<YggdrasilRole> roles,
    String scopedMandatorId,
    String environment,
    boolean testActorSwitcherEnabled
) {
}
