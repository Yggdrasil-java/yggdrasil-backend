package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import dev.yggdrasil.backend.domain.ReferenceListStore;
import dev.yggdrasil.core.masterdata.ReferenceList;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoReferenceListStore implements ReferenceListStore {

    private static final String GLOBAL_SCOPE = "__GLOBAL__";

    private final MongoCollection<Document> collection;

    public MongoReferenceListStore(MongoDatabase database) {
        this.collection = database.getCollection("reference_lists");
    }

    @Override
    public List<ReferenceList> findAll() {
        List<ReferenceList> results = new ArrayList<>();
        for (Document doc : collection.find().sort(Sorts.ascending("mandatorId", "name"))) {
            results.add(toReferenceList(doc));
        }
        return results;
    }

    @Override
    public List<ReferenceList> findByMandator(String mandatorId) {
        List<ReferenceList> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", toScope(mandatorId))).sort(Sorts.ascending("name"))) {
            results.add(toReferenceList(doc));
        }
        return results;
    }

    @Override
    public Optional<ReferenceList> findByScopeAndName(String mandatorId, String listName) {
        Document doc = collection.find(Filters.and(
            Filters.eq("mandatorId", toScope(mandatorId)),
            Filters.eq("name", listName)
        )).first();
        return doc == null ? Optional.empty() : Optional.of(toReferenceList(doc));
    }

    @Override
    public ReferenceList upsert(ReferenceList list) {
        String scope = toScope(list.mandatorId());
        String id = scope + "::" + list.name();
        Document doc = new Document("_id", id)
            .append("mandatorId", scope)
            .append("name", list.name())
            .append("description", list.description())
            .append("caseInsensitive", list.caseInsensitive())
            .append("entries", new ArrayList<>(list.entries()))
            .append("updatedAt", Instant.now().toString());

        collection.replaceOne(Filters.eq("_id", id), doc, new ReplaceOptions().upsert(true));

        return new ReferenceList(
            list.name(),
            list.description(),
            GLOBAL_SCOPE.equals(scope) ? null : scope,
            list.caseInsensitive(),
            list.entries()
        );
    }

    @Override
    public boolean delete(String mandatorId, String listName) {
        long deleted = collection.deleteOne(Filters.and(
            Filters.eq("mandatorId", toScope(mandatorId)),
            Filters.eq("name", listName)
        )).getDeletedCount();
        return deleted > 0;
    }

    private ReferenceList toReferenceList(Document doc) {
        String rawScope = doc.getString("mandatorId");
        String mandatorId = GLOBAL_SCOPE.equals(rawScope) ? null : rawScope;
        List<String> rawEntries = doc.getList("entries", String.class);
        Set<String> entries = rawEntries == null ? Set.of() : new LinkedHashSet<>(rawEntries);
        return new ReferenceList(
            doc.getString("name"),
            doc.getString("description"),
            mandatorId,
            Boolean.TRUE.equals(doc.getBoolean("caseInsensitive")),
            entries
        );
    }

    private String toScope(String mandatorId) {
        return (mandatorId == null || mandatorId.isBlank()) ? GLOBAL_SCOPE : mandatorId;
    }
}
