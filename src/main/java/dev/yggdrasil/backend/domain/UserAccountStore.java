package dev.yggdrasil.backend.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for platform {@link UserAccount} records (implemented by SQLite and MongoDB stores).
 */
public interface UserAccountStore {

    void insert(UserAccount account);

    void update(UserAccount account);

    void updatePassword(String accountId, String passwordHash, Instant updatedAt);

    void touchLastLogin(String accountId, Instant lastLoginAt);

    boolean deleteById(String accountId);

    Optional<UserAccount> findById(String accountId);

    Optional<UserAccount> findByUsername(String normalizedUsername);

    Optional<UserAccount> findByEmail(String normalizedEmail);

    Optional<UserAccount> findByUsernameOrEmail(String normalizedIdentifier);

    List<UserAccount> findAll();

    long countAll();

    long countActiveAdministrators();
}
