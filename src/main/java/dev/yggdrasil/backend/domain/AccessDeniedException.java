package dev.yggdrasil.backend.domain;

/**
 * Thrown when an authenticated caller violates RBAC, mandator isolation, or 4-eyes dual-control rules.
 */
public class AccessDeniedException extends RuntimeException {

    public AccessDeniedException(String message) {
        super(message);
    }
}
