package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * Platform user account with salted PBKDF2 password hash and RBAC {@link YggdrasilRole} assignments.
 */
public record UserAccount(
    String id,
    String username,
    String email,
    String fullName,
    String passwordHash,
    Set<YggdrasilRole> roles,
    boolean active,
    Instant createdAt,
    Instant updatedAt,
    Instant lastLoginAt
) {

    public UserAccount {
        roles = (roles == null || roles.isEmpty())
            ? Set.of(YggdrasilRole.VIEWER)
            : Set.copyOf(EnumSet.copyOf(roles));
    }

    public boolean isAdministrator() {
        return roles.contains(YggdrasilRole.ADMIN);
    }
}
