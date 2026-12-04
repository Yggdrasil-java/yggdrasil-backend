package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.AuthenticationResponse;
import dev.yggdrasil.backend.api.dto.AuthenticationStatusResponse;
import dev.yggdrasil.backend.api.dto.LoginRequest;
import dev.yggdrasil.backend.api.dto.RegisterAccountRequest;
import dev.yggdrasil.backend.api.dto.UserAccountResponse;
import dev.yggdrasil.backend.application.UserAccountService;
import dev.yggdrasil.backend.domain.AccessDeniedException;
import dev.yggdrasil.backend.domain.AuthenticatedPrincipal;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.security.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Self-service account registration, password login, and session introspection endpoints.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthenticationController {

    private final UserAccountService userAccountService;
    private final YggdrasilProperties properties;

    public AuthenticationController(
        UserAccountService userAccountService,
        YggdrasilProperties properties
    ) {
        this.userAccountService = userAccountService;
        this.properties = properties;
    }

    @GetMapping("/status")
    public AuthenticationStatusResponse status() {
        return new AuthenticationStatusResponse(
            userAccountService.hasAnyAccount(),
            properties.security().enabled()
        );
    }

    @GetMapping("/me")
    public UserAccountResponse currentAccount() {
        AuthenticatedPrincipal principal = SecurityContextHolder.current()
            .orElseThrow(() -> new AccessDeniedException("Authentication required."));
        return userAccountService.getByUsername(principal.username());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthenticationResponse register(@RequestBody RegisterAccountRequest request) {
        return userAccountService.registerSelfService(request);
    }

    @PostMapping("/login")
    public AuthenticationResponse login(@RequestBody LoginRequest request) {
        return userAccountService.authenticate(request);
    }
}
