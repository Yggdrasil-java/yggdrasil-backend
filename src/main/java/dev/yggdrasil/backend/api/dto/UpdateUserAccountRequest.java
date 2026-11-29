package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.backend.domain.YggdrasilRole;

import java.util.Set;

public record UpdateUserAccountRequest(
    String email,
    String fullName,
    Set<YggdrasilRole> roles,
    Boolean active
) {
}
