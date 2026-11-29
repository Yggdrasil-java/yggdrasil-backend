package dev.yggdrasil.backend.api.dto;

public record RegisterAccountRequest(
    String username,
    String email,
    String fullName,
    String password
) {
}
