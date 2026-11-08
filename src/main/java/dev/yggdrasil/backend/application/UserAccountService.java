package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.api.dto.AuthenticationResponse;
import dev.yggdrasil.backend.api.dto.CreateUserAccountRequest;
import dev.yggdrasil.backend.api.dto.LoginRequest;
import dev.yggdrasil.backend.api.dto.RegisterAccountRequest;
import dev.yggdrasil.backend.api.dto.ResetPasswordRequest;
import dev.yggdrasil.backend.api.dto.UpdateUserAccountRequest;
import dev.yggdrasil.backend.api.dto.UserAccountResponse;
import dev.yggdrasil.backend.domain.AccessDeniedException;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.backend.domain.UserAccount;
import dev.yggdrasil.backend.domain.UserAccountStore;
import dev.yggdrasil.backend.domain.YggdrasilRole;
import dev.yggdrasil.backend.infrastructure.security.JwtTokenVerifier;
import dev.yggdrasil.backend.infrastructure.security.PasswordHasher;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Application service coordinating self-service registration, password login with HS256 JWT
 * issuance, and administrative user account lifecycle management.
 */
@Service
public class UserAccountService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9._-]{3,40}$");
    private static final Duration TOKEN_TIME_TO_LIVE = Duration.ofHours(12);
    private static final int MINIMUM_PASSWORD_LENGTH = 8;
    private static final int MAXIMUM_PASSWORD_LENGTH = 128;

    private final UserAccountStore userAccountStore;
    private final PasswordHasher passwordHasher;
    private final JwtTokenVerifier jwtTokenVerifier;

    public UserAccountService(
        UserAccountStore userAccountStore,
        PasswordHasher passwordHasher,
        JwtTokenVerifier jwtTokenVerifier
    ) {
        this.userAccountStore = userAccountStore;
        this.passwordHasher = passwordHasher;
        this.jwtTokenVerifier = jwtTokenVerifier;
    }

    public AuthenticationResponse registerSelfService(RegisterAccountRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Registration payload is required.");
        }
        String username = validateAndNormalizeUsername(request.username());
        String email = validateAndNormalizeEmail(request.email());
        String fullName = validateFullName(request.fullName());
        validatePassword(request.password());
        ensureUniqueUsernameAndEmail(username, email, null);

        boolean firstPlatformAccount = userAccountStore.countAll() == 0;
        Set<YggdrasilRole> assignedRoles = firstPlatformAccount
            ? Set.of(YggdrasilRole.ADMIN, YggdrasilRole.APPROVER, YggdrasilRole.AUTHOR)
            : Set.of(YggdrasilRole.AUTHOR);

        Instant now = Instant.now();
        UserAccount account = new UserAccount(
            UUID.randomUUID().toString(),
            username,
            email,
            fullName,
            passwordHasher.hash(request.password()),
            assignedRoles,
            true,
            now,
            now,
            now
        );
        userAccountStore.insert(account);
        return issueAuthenticationResponse(account);
    }

    public AuthenticationResponse authenticate(LoginRequest request) {
        if (request == null
            || request.identifier() == null || request.identifier().isBlank()
            || request.password() == null || request.password().isBlank()) {
            throw new IllegalArgumentException("Username or email and password are required.");
        }

        String normalizedIdentifier = request.identifier().trim().toLowerCase(Locale.ROOT);
        UserAccount account = userAccountStore.findByUsernameOrEmail(normalizedIdentifier)
            .orElseThrow(() -> new AccessDeniedException("Invalid username/email or password."));

        if (!passwordHasher.verify(request.password(), account.passwordHash())) {
            throw new AccessDeniedException("Invalid username/email or password.");
        }
        if (!account.active()) {
            throw new AccessDeniedException("This user account is currently disabled.");
        }

        Instant now = Instant.now();
        userAccountStore.touchLastLogin(account.id(), now);
        UserAccount loggedIn = new UserAccount(
            account.id(),
            account.username(),
            account.email(),
            account.fullName(),
            account.passwordHash(),
            account.roles(),
            account.active(),
            account.createdAt(),
            account.updatedAt(),
            now
        );
        return issueAuthenticationResponse(loggedIn);
    }

    public boolean hasAnyAccount() {
        return userAccountStore.countAll() > 0;
    }

    public UserAccountResponse getByUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new ResourceNotFoundException("Authenticated account not found.");
        }
        return userAccountStore.findByUsername(username.trim().toLowerCase(Locale.ROOT))
            .map(UserAccountResponse::fromDomain)
            .orElseThrow(() -> new ResourceNotFoundException("User account not found: " + username));
    }

    public List<UserAccountResponse> listAll() {
        return userAccountStore.findAll().stream()
            .map(UserAccountResponse::fromDomain)
            .toList();
    }

    public UserAccountResponse getById(String accountId) {
        return UserAccountResponse.fromDomain(requireAccount(accountId));
    }

    public UserAccountResponse createAccount(CreateUserAccountRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Account creation payload is required.");
        }
        String username = validateAndNormalizeUsername(request.username());
        String email = validateAndNormalizeEmail(request.email());
        String fullName = validateFullName(request.fullName());
        validatePassword(request.password());
        ensureUniqueUsernameAndEmail(username, email, null);

        Set<YggdrasilRole> roles = (request.roles() == null || request.roles().isEmpty())
            ? Set.of(YggdrasilRole.AUTHOR)
            : Set.copyOf(EnumSet.copyOf(request.roles()));
        boolean active = request.active() == null || request.active();

        Instant now = Instant.now();
        UserAccount account = new UserAccount(
            UUID.randomUUID().toString(),
            username,
            email,
            fullName,
            passwordHasher.hash(request.password()),
            roles,
            active,
            now,
            now,
            null
        );
        userAccountStore.insert(account);
        return UserAccountResponse.fromDomain(account);
    }

    public UserAccountResponse updateAccount(String accountId, UpdateUserAccountRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Account update payload is required.");
        }
        UserAccount existing = requireAccount(accountId);

        String nextEmail = (request.email() == null || request.email().isBlank())
            ? existing.email()
            : validateAndNormalizeEmail(request.email());
        String nextFullName = (request.fullName() == null || request.fullName().isBlank())
            ? existing.fullName()
            : validateFullName(request.fullName());
        Set<YggdrasilRole> nextRoles = (request.roles() == null || request.roles().isEmpty())
            ? existing.roles()
            : Set.copyOf(EnumSet.copyOf(request.roles()));
        boolean nextActive = request.active() == null ? existing.active() : request.active();

        if (!nextEmail.equals(existing.email())) {
            userAccountStore.findByEmail(nextEmail).ifPresent(conflict -> {
                if (!conflict.id().equals(existing.id())) {
                    throw new IllegalArgumentException("Email is already registered: " + nextEmail);
                }
            });
        }

        boolean losesActiveAdmin = existing.active() && existing.isAdministrator()
            && (!nextActive || !nextRoles.contains(YggdrasilRole.ADMIN));
        if (losesActiveAdmin && userAccountStore.countActiveAdministrators() <= 1) {
            throw new IllegalArgumentException(
                "Cannot disable or remove ADMIN role from the last active administrator account."
            );
        }

        UserAccount updated = new UserAccount(
            existing.id(),
            existing.username(),
            nextEmail,
            nextFullName,
            existing.passwordHash(),
            nextRoles,
            nextActive,
            existing.createdAt(),
            Instant.now(),
            existing.lastLoginAt()
        );
        userAccountStore.update(updated);
        return UserAccountResponse.fromDomain(updated);
    }

    public void resetPassword(String accountId, ResetPasswordRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Password reset payload is required.");
        }
        requireAccount(accountId);
        validatePassword(request.newPassword());
        userAccountStore.updatePassword(accountId, passwordHasher.hash(request.newPassword()), Instant.now());
    }

    public void deleteAccount(String accountId) {
        UserAccount existing = requireAccount(accountId);
        if (existing.active() && existing.isAdministrator()
            && userAccountStore.countActiveAdministrators() <= 1) {
            throw new IllegalArgumentException("Cannot delete the last active administrator account.");
        }
        userAccountStore.deleteById(accountId);
    }

    private UserAccount requireAccount(String accountId) {
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("Account id is required.");
        }
        return userAccountStore.findById(accountId.trim())
            .orElseThrow(() -> new ResourceNotFoundException("User account not found: " + accountId));
    }

    private AuthenticationResponse issueAuthenticationResponse(UserAccount account) {
        String token = jwtTokenVerifier.issueToken(account, TOKEN_TIME_TO_LIVE);
        return new AuthenticationResponse(
            token,
            "Bearer",
            TOKEN_TIME_TO_LIVE.toSeconds(),
            UserAccountResponse.fromDomain(account)
        );
    }

    private void ensureUniqueUsernameAndEmail(String username, String email, String ignoreAccountId) {
        userAccountStore.findByUsername(username).ifPresent(existing -> {
            if (!existing.id().equals(ignoreAccountId)) {
                throw new IllegalArgumentException("Username is already taken: " + username);
            }
        });
        userAccountStore.findByEmail(email).ifPresent(existing -> {
            if (!existing.id().equals(ignoreAccountId)) {
                throw new IllegalArgumentException("Email is already registered: " + email);
            }
        });
    }

    private String validateAndNormalizeUsername(String rawUsername) {
        if (rawUsername == null || rawUsername.isBlank()) {
            throw new IllegalArgumentException("Username is required.");
        }
        String normalized = rawUsername.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(
                "Username must be 3-40 characters using only letters, digits, '.', '_' or '-'."
            );
        }
        return normalized;
    }

    private String validateAndNormalizeEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new IllegalArgumentException("Email is required.");
        }
        String normalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        int atIndex = normalized.indexOf('@');
        if (atIndex <= 0 || atIndex == normalized.length() - 1 || normalized.contains(" ") || normalized.length() > 160) {
            throw new IllegalArgumentException("Please provide a valid email address.");
        }
        return normalized;
    }

    private String validateFullName(String rawFullName) {
        if (rawFullName == null || rawFullName.isBlank()) {
            throw new IllegalArgumentException("Full name is required.");
        }
        String trimmed = rawFullName.trim();
        if (trimmed.length() > 120) {
            throw new IllegalArgumentException("Full name must be at most 120 characters.");
        }
        return trimmed;
    }

    private void validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < MINIMUM_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                "Password must be at least " + MINIMUM_PASSWORD_LENGTH + " characters long."
            );
        }
        if (rawPassword.length() > MAXIMUM_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                "Password must be at most " + MAXIMUM_PASSWORD_LENGTH + " characters long."
            );
        }
    }
}
