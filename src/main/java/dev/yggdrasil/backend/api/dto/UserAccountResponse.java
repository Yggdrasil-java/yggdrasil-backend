package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.domain.UserAccount;
import dev.yggdrasil.backend.domain.YggdrasilRole;

import java.time.Instant;
import java.util.Set;

public record UserAccountResponse(
    String id,
    String username,
    String email,
    String fullName,
    Set<YggdrasilRole> roles,
    boolean active,
    Instant createdAt,
    Instant updatedAt,
    Instant lastLoginAt
) {

    public static UserAccountResponse fromDomain(UserAccount account) {
        return new UserAccountResponse(
            account.id(),
            account.username(),
            account.email(),
            account.fullName(),
            account.roles(),
            account.active(),
            account.createdAt(),
            account.updatedAt(),
            account.lastLoginAt()
        );
    }
}
