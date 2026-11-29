package dev.yggdrasil.backend.api.dto;

public record LoginRequest(
    String identifier,
    String password
) {
}
