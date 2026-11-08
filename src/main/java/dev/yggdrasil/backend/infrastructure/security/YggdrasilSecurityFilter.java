package dev.yggdrasil.backend.infrastructure.security;

import dev.yggdrasil.backend.application.ApiKeyService;
import dev.yggdrasil.backend.domain.AuthenticatedPrincipal;
import dev.yggdrasil.backend.domain.MandatorApiKey;
import dev.yggdrasil.backend.domain.YggdrasilRole;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.SecurityProperties;
import dev.yggdrasil.core.serialization.ModelSerializer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces mandator-scoped API Key authentication for runtime evaluation endpoints and
 * OIDC/JWT RBAC ({@link YggdrasilRole}) for administrative and authoring APIs.
 * When {@code yggdrasil.security.enabled=false}, populates a configurable dev actor so
 * local development and 4-eyes approval testing work without an external identity provider.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class YggdrasilSecurityFilter extends OncePerRequestFilter {

    private static final Pattern EVALUATE_MANDATOR_PATTERN =
        Pattern.compile("^/api/v1/mandators/([^/]+)/evaluate(?:/.*)?$");

    private final SecurityProperties securityProperties;
    private final ApiKeyService apiKeyService;
    private final JwtTokenVerifier jwtTokenVerifier;
    private final ModelSerializer serializer;

    public YggdrasilSecurityFilter(
        YggdrasilProperties properties,
        ApiKeyService apiKeyService,
        JwtTokenVerifier jwtTokenVerifier,
        ModelSerializer serializer
    ) {
        this.securityProperties = properties.security();
        this.apiKeyService = apiKeyService;
        this.jwtTokenVerifier = jwtTokenVerifier;
        this.serializer = serializer;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();

        if ("OPTIONS".equalsIgnoreCase(method) || !path.startsWith("/api/")) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            if (("POST".equalsIgnoreCase(method)
                && ("/api/v1/auth/login".equals(path) || "/api/v1/auth/register".equals(path)))
                || ("GET".equalsIgnoreCase(method) && "/api/v1/auth/status".equals(path))) {
                filterChain.doFilter(request, response);
                return;
            }

            if (!securityProperties.enabled()) {
                AuthenticatedPrincipal principal = authenticateRequest(request)
                    .orElseGet(() -> resolveDevPrincipal(request));
                SecurityContextHolder.set(principal);
                filterChain.doFilter(request, response);
                return;
            }

            if ("GET".equalsIgnoreCase(method) && "/api/v1/security/me".equals(path)) {
                authenticateRequest(request).ifPresent(SecurityContextHolder::set);
                filterChain.doFilter(request, response);
                return;
            }

            Optional<AuthenticatedPrincipal> principalOpt = authenticateRequest(request);
            if (principalOpt.isEmpty()) {
                writeProblem(response, HttpStatus.UNAUTHORIZED, "Unauthorized", "Valid Bearer JWT or X-API-Key required.", path);
                return;
            }

            AuthenticatedPrincipal principal = principalOpt.get();
            if (!isAuthorized(principal, method, path)) {
                writeProblem(
                    response,
                    HttpStatus.FORBIDDEN,
                    "Forbidden",
                    "Caller '" + principal.username() + "' is not authorized for " + method + " " + path,
                    path
                );
                return;
            }

            SecurityContextHolder.set(principal);
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clear();
        }
    }

    private Optional<AuthenticatedPrincipal> authenticateRequest(HttpServletRequest request) {
        String rawApiKey = request.getHeader(securityProperties.apiKeyHeader());
        if (rawApiKey != null && !rawApiKey.isBlank()) {
            Optional<MandatorApiKey> validKey = apiKeyService.authenticate(rawApiKey);
            if (validKey.isPresent()) {
                MandatorApiKey key = validKey.get();
                return Optional.of(new AuthenticatedPrincipal(
                    "apikey:" + key.name(),
                    Set.of(),
                    key.mandatorId(),
                    key.id(),
                    true
                ));
            }
            return Optional.empty();
        }

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return jwtTokenVerifier.verify(authHeader.substring(7));
        }

        return Optional.empty();
    }

    private boolean isAuthorized(AuthenticatedPrincipal principal, String method, String path) {
        Matcher evalMatcher = EVALUATE_MANDATOR_PATTERN.matcher(path);
        if (evalMatcher.matches() && !path.endsWith("/playground")) {
            return principal.canEvaluateMandator(evalMatcher.group(1));
        }

        // API keys are strictly restricted to runtime /evaluate endpoints of their own mandator
        if (principal.apiKeyAuthenticated()) {
            return false;
        }

        // Admin-only routes
        if (path.contains("/api-keys")
            || path.startsWith("/api/v1/accounts")
            || (path.contains("/webhooks") && !"GET".equalsIgnoreCase(method))
            || path.equals("/api/v1/observability/reset")
            || path.equals("/api/v1/system/cache/purge-expired")
            || (path.matches("^/api/v1/mandators/[^/]+$") && ("PUT".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method)))) {
            return principal.hasRole(YggdrasilRole.ADMIN);
        }

        // Approval & rollback routes require APPROVER or ADMIN
        if (path.endsWith("/approve-promotion")
            || path.endsWith("/reject-promotion")
            || path.endsWith("/rollback")
            || path.endsWith("/promote")) {
            return principal.hasAnyRole(YggdrasilRole.APPROVER, YggdrasilRole.ADMIN);
        }

        // Read-only & dry-run analytics routes allow VIEWER+
        if ("GET".equalsIgnoreCase(method)
            || path.equals("/api/v1/sandbox/evaluate")
            || path.endsWith("/events/search")
            || path.endsWith("/simulations")
            || path.endsWith("/playground")
            || path.endsWith("/validate")
            || path.endsWith("/validate-draft")) {
            return principal.hasAnyRole(
                YggdrasilRole.VIEWER,
                YggdrasilRole.AUTHOR,
                YggdrasilRole.APPROVER,
                YggdrasilRole.ADMIN
            );
        }

        // Authoring mutations (revisions, lists, ingest, request-promotion) require AUTHOR or ADMIN
        return principal.hasAnyRole(YggdrasilRole.AUTHOR, YggdrasilRole.ADMIN);
    }

    private AuthenticatedPrincipal resolveDevPrincipal(HttpServletRequest request) {
        String actorHeader = request.getHeader("X-Yggdrasil-Actor");
        String username = (actorHeader != null && !actorHeader.isBlank())
            ? actorHeader.trim()
            : securityProperties.devUsername();

        String rolesHeader = request.getHeader("X-Yggdrasil-Roles");
        Set<YggdrasilRole> roles = EnumSet.noneOf(YggdrasilRole.class);
        if (rolesHeader != null && !rolesHeader.isBlank()) {
            for (String token : rolesHeader.split("[,\\s]+")) {
                try {
                    roles.add(YggdrasilRole.valueOf(token.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (roles.isEmpty()) {
            roles.add(YggdrasilRole.ADMIN);
        }
        return new AuthenticatedPrincipal(username, roles, null, null, false);
    }

    private void writeProblem(
        HttpServletResponse response,
        HttpStatus status,
        String title,
        String detail,
        String path
    ) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(path));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(serializer.toJson(problem));
    }
}
