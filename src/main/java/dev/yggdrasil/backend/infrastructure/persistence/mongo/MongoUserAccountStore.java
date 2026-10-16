package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import dev.yggdrasil.backend.domain.UserAccount;
import dev.yggdrasil.backend.domain.UserAccountStore;
import dev.yggdrasil.backend.domain.YggdrasilRole;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoUserAccountStore implements UserAccountStore {

    private final MongoCollection<Document> collection;

    public MongoUserAccountStore(MongoDatabase database) {
        this.collection = database.getCollection("user_accounts");
        this.collection.createIndex(Indexes.ascending("username"), new IndexOptions().unique(true));
        this.collection.createIndex(Indexes.ascending("email"), new IndexOptions().unique(true));
    }

    @Override
    public void insert(UserAccount account) {
        Document document = new Document("_id", account.id())
            .append("username", account.username())
            .append("email", account.email())
            .append("fullName", account.fullName())
            .append("passwordHash", account.passwordHash())
            .append("roles", account.roles().stream().map(Enum::name).sorted().toList())
            .append("active", account.active())
            .append("createdAtIso", account.createdAt().toString())
            .append("updatedAtIso", account.updatedAt().toString())
            .append("lastLoginAtIso", account.lastLoginAt() == null ? null : account.lastLoginAt().toString());
        collection.insertOne(document);
    }

    @Override
    public void update(UserAccount account) {
        collection.updateOne(
            Filters.eq("_id", account.id()),
            Updates.combine(
                Updates.set("email", account.email()),
                Updates.set("fullName", account.fullName()),
                Updates.set("roles", account.roles().stream().map(Enum::name).sorted().toList()),
                Updates.set("active", account.active()),
                Updates.set("updatedAtIso", account.updatedAt().toString())
            )
        );
    }

    @Override
    public void updatePassword(String accountId, String passwordHash, Instant updatedAt) {
        collection.updateOne(
            Filters.eq("_id", accountId),
            Updates.combine(
                Updates.set("passwordHash", passwordHash),
                Updates.set("updatedAtIso", updatedAt.toString())
            )
        );
    }

    @Override
    public void touchLastLogin(String accountId, Instant lastLoginAt) {
        collection.updateOne(
            Filters.eq("_id", accountId),
            Updates.set("lastLoginAtIso", lastLoginAt.toString())
        );
    }

    @Override
    public boolean deleteById(String accountId) {
        return collection.deleteOne(Filters.eq("_id", accountId)).getDeletedCount() > 0;
    }

    @Override
    public Optional<UserAccount> findById(String accountId) {
        Document document = collection.find(Filters.eq("_id", accountId)).first();
        return document == null ? Optional.empty() : Optional.of(toModel(document));
    }

    @Override
    public Optional<UserAccount> findByUsername(String normalizedUsername) {
        Document document = collection.find(Filters.eq("username", normalizedUsername)).first();
        return document == null ? Optional.empty() : Optional.of(toModel(document));
    }

    @Override
    public Optional<UserAccount> findByEmail(String normalizedEmail) {
        Document document = collection.find(Filters.eq("email", normalizedEmail)).first();
        return document == null ? Optional.empty() : Optional.of(toModel(document));
    }

    @Override
    public Optional<UserAccount> findByUsernameOrEmail(String normalizedIdentifier) {
        Document document = collection.find(
            Filters.or(
                Filters.eq("username", normalizedIdentifier),
                Filters.eq("email", normalizedIdentifier)
            )
        ).first();
        return document == null ? Optional.empty() : Optional.of(toModel(document));
    }

    @Override
    public List<UserAccount> findAll() {
        List<UserAccount> results = new ArrayList<>();
        for (Document document : collection.find().sort(Sorts.descending("createdAtIso"))) {
            results.add(toModel(document));
        }
        return results;
    }

    @Override
    public long countAll() {
        return collection.countDocuments();
    }

    @Override
    public long countActiveAdministrators() {
        return collection.countDocuments(
            Filters.and(Filters.eq("active", true), Filters.eq("roles", YggdrasilRole.ADMIN.name()))
        );
    }

    private UserAccount toModel(Document document) {
        List<String> rawRoles = document.getList("roles", String.class);
        Set<YggdrasilRole> roles = EnumSet.noneOf(YggdrasilRole.class);
        if (rawRoles != null) {
            for (String raw : rawRoles) {
                try {
                    roles.add(YggdrasilRole.valueOf(raw));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        String lastLoginIso = document.getString("lastLoginAtIso");
        return new UserAccount(
            document.getString("_id"),
            document.getString("username"),
            document.getString("email"),
            document.getString("fullName"),
            document.getString("passwordHash"),
            roles.isEmpty() ? Set.of(YggdrasilRole.VIEWER) : roles,
            Boolean.TRUE.equals(document.getBoolean("active")),
            Instant.parse(document.getString("createdAtIso")),
            Instant.parse(document.getString("updatedAtIso")),
            lastLoginIso == null ? null : Instant.parse(lastLoginIso)
        );
    }
}
