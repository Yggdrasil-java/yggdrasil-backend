package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.SecurityPrincipalResponse;
import dev.yggdrasil.backend.domain.AuthenticatedPrincipal;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.security.SecurityContextHolder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/security")
public class SecurityStatusController {

    private static final Set<String> TEST_ENVIRONMENTS = Set.of("local", "dev", "development", "test", "testing", "sandbox", "docker");

    private final YggdrasilProperties properties;
    private final String environment;

    public SecurityStatusController(
        YggdrasilProperties properties,
        @Value("${YGGDRASIL_ENVIRONMENT:local}") String environment
    ) {
        this.properties = properties;
        this.environment = (environment == null || environment.isBlank()) ? "local" : environment.trim();
    }

    @GetMapping("/me")
    public SecurityPrincipalResponse currentPrincipal() {
        boolean securityEnabled = properties.security().enabled();
        boolean testSwitcherEnabled = false;

        return SecurityContextHolder.current()
            .map(principal -> toResponse(securityEnabled, true, principal, testSwitcherEnabled))
            .orElseGet(() -> new SecurityPrincipalResponse(
                securityEnabled,
                false,
                "anonymous",
                Set.of(),
                null,
                environment,
                testSwitcherEnabled
            ));
    }

    private SecurityPrincipalResponse toResponse(
        boolean securityEnabled,
        boolean authenticated,
        AuthenticatedPrincipal principal,
        boolean testSwitcherEnabled
    ) {
        return new SecurityPrincipalResponse(
            securityEnabled,
            authenticated,
            principal.username(),
            principal.roles(),
            principal.scopedMandatorId(),
            environment,
            testSwitcherEnabled
        );
    }
}
