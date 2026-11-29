package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.domain.YggdrasilRole;

import java.util.Set;

public record CreateUserAccountRequest(
    String username,
    String email,
    String fullName,
    String password,
    Set<YggdrasilRole> roles,
    Boolean active
) {
}
