package dev.yggdrasil.backend.infrastructure.security;

import dev.yggdrasil.backend.domain.AuthenticatedPrincipal;
import dev.yggdrasil.backend.domain.YggdrasilRole;

import java.util.Optional;
import java.util.Set;

/**
 * Request-scoped holder for the active {@link AuthenticatedPrincipal}.
 */
public final class SecurityContextHolder {

    private static final ThreadLocal<AuthenticatedPrincipal> CURRENT = new ThreadLocal<>();

    private static final AuthenticatedPrincipal SYSTEM_DEFAULT = new AuthenticatedPrincipal(
        "system",
        Set.of(YggdrasilRole.ADMIN),
        null,
        null,
        false
    );

    private SecurityContextHolder() {
    }

    public static void set(AuthenticatedPrincipal principal) {
        CURRENT.set(principal);
    }

    public static Optional<AuthenticatedPrincipal> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static AuthenticatedPrincipal currentOrDefault(String fallbackUsername) {
        AuthenticatedPrincipal principal = CURRENT.get();
        if (principal != null) {
            return principal;
        }
        if (fallbackUsername != null && !fallbackUsername.isBlank()) {
            return new AuthenticatedPrincipal(fallbackUsername, Set.of(YggdrasilRole.ADMIN), null, null, false);
        }
        return SYSTEM_DEFAULT;
    }

    public static String currentUsername() {
        return currentOrDefault(null).username();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
