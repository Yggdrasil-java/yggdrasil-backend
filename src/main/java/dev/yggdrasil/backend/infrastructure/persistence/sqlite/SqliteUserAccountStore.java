package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import dev.yggdrasil.backend.domain.UserAccount;
import dev.yggdrasil.backend.domain.UserAccountStore;
import dev.yggdrasil.backend.domain.YggdrasilRole;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteUserAccountStore implements UserAccountStore {

    private final JdbcClient jdbcClient;

    public SqliteUserAccountStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void insert(UserAccount account) {
        jdbcClient.sql("""
                INSERT INTO user_accounts (
                    id, username, email, full_name, password_hash, roles_csv,
                    active, created_at_iso, updated_at_iso, last_login_at_iso
                )
                VALUES (
                    :id, :username, :email, :fullName, :passwordHash, :rolesCsv,
                    :active, :createdAtIso, :updatedAtIso, :lastLoginAtIso
                )
                """)
            .param("id", account.id())
            .param("username", account.username())
            .param("email", account.email())
            .param("fullName", account.fullName())
            .param("passwordHash", account.passwordHash())
            .param("rolesCsv", serializeRoles(account.roles()))
            .param("active", account.active() ? 1 : 0)
            .param("createdAtIso", account.createdAt().toString())
            .param("updatedAtIso", account.updatedAt().toString())
            .param("lastLoginAtIso", account.lastLoginAt() == null ? null : account.lastLoginAt().toString())
            .update();
    }

    @Override
    public void update(UserAccount account) {
        jdbcClient.sql("""
                UPDATE user_accounts
                SET email = :email,
                    full_name = :fullName,
                    roles_csv = :rolesCsv,
                    active = :active,
                    updated_at_iso = :updatedAtIso
                WHERE id = :id
                """)
            .param("id", account.id())
            .param("email", account.email())
            .param("fullName", account.fullName())
            .param("rolesCsv", serializeRoles(account.roles()))
            .param("active", account.active() ? 1 : 0)
            .param("updatedAtIso", account.updatedAt().toString())
            .update();
    }

    @Override
    public void updatePassword(String accountId, String passwordHash, Instant updatedAt) {
        jdbcClient.sql("""
                UPDATE user_accounts
                SET password_hash = :passwordHash,
                    updated_at_iso = :updatedAtIso
                WHERE id = :id
                """)
            .param("id", accountId)
            .param("passwordHash", passwordHash)
            .param("updatedAtIso", updatedAt.toString())
            .update();
    }

    @Override
    public void touchLastLogin(String accountId, Instant lastLoginAt) {
        jdbcClient.sql("""
                UPDATE user_accounts
                SET last_login_at_iso = :lastLoginAtIso
                WHERE id = :id
                """)
            .param("id", accountId)
            .param("lastLoginAtIso", lastLoginAt.toString())
            .update();
    }

    @Override
    public boolean deleteById(String accountId) {
        int deleted = jdbcClient.sql("DELETE FROM user_accounts WHERE id = :id")
            .param("id", accountId)
            .update();
        return deleted > 0;
    }

    @Override
    public Optional<UserAccount> findById(String accountId) {
        return jdbcClient.sql("""
                SELECT id, username, email, full_name, password_hash, roles_csv,
                       active, created_at_iso, updated_at_iso, last_login_at_iso
                FROM user_accounts
                WHERE id = :id
                """)
            .param("id", accountId)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public Optional<UserAccount> findByUsername(String normalizedUsername) {
        return jdbcClient.sql("""
                SELECT id, username, email, full_name, password_hash, roles_csv,
                       active, created_at_iso, updated_at_iso, last_login_at_iso
                FROM user_accounts
                WHERE username = :username
                """)
            .param("username", normalizedUsername)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public Optional<UserAccount> findByEmail(String normalizedEmail) {
        return jdbcClient.sql("""
                SELECT id, username, email, full_name, password_hash, roles_csv,
                       active, created_at_iso, updated_at_iso, last_login_at_iso
                FROM user_accounts
                WHERE email = :email
                """)
            .param("email", normalizedEmail)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public Optional<UserAccount> findByUsernameOrEmail(String normalizedIdentifier) {
        return jdbcClient.sql("""
                SELECT id, username, email, full_name, password_hash, roles_csv,
                       active, created_at_iso, updated_at_iso, last_login_at_iso
                FROM user_accounts
                WHERE username = :identifier OR email = :identifier
                """)
            .param("identifier", normalizedIdentifier)
            .query((rs, rowNum) -> mapRow(rs))
            .optional();
    }

    @Override
    public List<UserAccount> findAll() {
        return jdbcClient.sql("""
                SELECT id, username, email, full_name, password_hash, roles_csv,
                       active, created_at_iso, updated_at_iso, last_login_at_iso
                FROM user_accounts
                ORDER BY created_at_iso DESC
                """)
            .query((rs, rowNum) -> mapRow(rs))
            .list();
    }

    @Override
    public long countAll() {
        Long count = jdbcClient.sql("SELECT COUNT(*) FROM user_accounts")
            .query(Long.class)
            .single();
        return count == null ? 0L : count;
    }

    @Override
    public long countActiveAdministrators() {
        return findAll().stream()
            .filter(account -> account.active() && account.isAdministrator())
            .count();
    }

    private UserAccount mapRow(ResultSet rs) throws SQLException {
        String lastLoginIso = rs.getString("last_login_at_iso");
        return new UserAccount(
            rs.getString("id"),
            rs.getString("username"),
            rs.getString("email"),
            rs.getString("full_name"),
            rs.getString("password_hash"),
            parseRoles(rs.getString("roles_csv")),
            rs.getInt("active") == 1,
            Instant.parse(rs.getString("created_at_iso")),
            Instant.parse(rs.getString("updated_at_iso")),
            lastLoginIso == null ? null : Instant.parse(lastLoginIso)
        );
    }

    private String serializeRoles(Set<YggdrasilRole> roles) {
        return roles.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    private Set<YggdrasilRole> parseRoles(String csv) {
        Set<YggdrasilRole> parsed = EnumSet.noneOf(YggdrasilRole.class);
        if (csv != null && !csv.isBlank()) {
            for (String token : csv.split(",")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    try {
                        parsed.add(YggdrasilRole.valueOf(trimmed));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        }
        return parsed.isEmpty() ? Set.of(YggdrasilRole.VIEWER) : parsed;
    }
}
