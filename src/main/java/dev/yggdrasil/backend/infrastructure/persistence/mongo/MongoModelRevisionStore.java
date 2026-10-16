package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Sorts;
import dev.yggdrasil.backend.domain.GovernanceAuditEntry;
import dev.yggdrasil.backend.domain.ModelRevisionStore;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoModelRevisionStore implements ModelRevisionStore {

    private final MongoCollection<Document> revisions;
    private final MongoCollection<Document> governanceAudit;
    private final ModelSerializer serializer;
    private final AtomicLong auditSequence = new AtomicLong(System.currentTimeMillis());

    public MongoModelRevisionStore(MongoDatabase database, ModelSerializer serializer) {
        this.revisions = database.getCollection("model_revisions");
        this.governanceAudit = database.getCollection("governance_audit");
        this.serializer = serializer;
    }

    @Override
    public Optional<ModelRevision> findById(String revisionId) {
        Document doc = revisions.find(Filters.eq("_id", revisionId)).first();
        return doc == null ? Optional.empty() : Optional.of(serializer.revisionFromJson(doc.getString("definitionJson")));
    }

    @Override
    public List<ModelRevision> findByMandator(String mandatorId) {
        List<ModelRevision> results = new ArrayList<>();
        for (Document doc : revisions.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.orderBy(Sorts.ascending("modelKey"), Sorts.descending("version")))) {
            results.add(serializer.revisionFromJson(doc.getString("definitionJson")));
        }
        return results;
    }

    @Override
    public List<ModelRevision> findByMandatorAndKey(String mandatorId, String modelKey) {
        List<ModelRevision> results = new ArrayList<>();
        for (Document doc : revisions.find(Filters.and(
                Filters.eq("mandatorId", mandatorId),
                Filters.eq("modelKey", modelKey)
            ))
            .sort(Sorts.descending("version"))) {
            results.add(serializer.revisionFromJson(doc.getString("definitionJson")));
        }
        return results;
    }

    @Override
    public Optional<ModelRevision> findChampion(String mandatorId, String modelKey) {
        Document doc = revisions.find(Filters.and(
                Filters.eq("mandatorId", mandatorId),
                Filters.eq("modelKey", modelKey),
                Filters.eq("status", RevisionStatus.CHAMPION.name())
            ))
            .sort(Sorts.descending("version"))
            .first();
        return doc == null ? Optional.empty() : Optional.of(serializer.revisionFromJson(doc.getString("definitionJson")));
    }

    @Override
    public List<ModelRevision> findAllChampions() {
        List<ModelRevision> results = new ArrayList<>();
        for (Document doc : revisions.find(Filters.eq("status", RevisionStatus.CHAMPION.name()))) {
            results.add(serializer.revisionFromJson(doc.getString("definitionJson")));
        }
        return results;
    }

    @Override
    public int nextVersion(String mandatorId, String modelKey) {
        Document latest = revisions.find(Filters.and(
                Filters.eq("mandatorId", mandatorId),
                Filters.eq("modelKey", modelKey)
            ))
            .sort(Sorts.descending("version"))
            .first();
        return latest == null ? 1 : latest.getInteger("version", 0) + 1;
    }

    @Override
    public void insert(ModelRevision revision) {
        revisions.insertOne(toDocument(revision));
    }

    @Override
    public void update(ModelRevision revision) {
        revisions.replaceOne(Filters.eq("_id", revision.id()), toDocument(revision), new ReplaceOptions().upsert(true));
    }

    @Override
    public void recordGovernanceAudit(
        String mandatorId,
        String action,
        String revisionId,
        String previousChampionId,
        String details
    ) {
        Instant now = Instant.now();
        Document doc = new Document("sequenceId", auditSequence.incrementAndGet())
            .append("mandatorId", mandatorId)
            .append("action", action)
            .append("revisionId", revisionId)
            .append("previousChampionId", previousChampionId)
            .append("details", details)
            .append("createdAtIso", now.toString())
            .append("createdAtEpochMillis", now.toEpochMilli());
        governanceAudit.insertOne(doc);
    }

    @Override
    public List<GovernanceAuditEntry> findGovernanceAudit(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        List<GovernanceAuditEntry> entries = new ArrayList<>();
        for (Document doc : governanceAudit.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.descending("createdAtEpochMillis"))
            .limit(safeLimit)) {
            entries.add(new GovernanceAuditEntry(
                doc.getLong("sequenceId"),
                doc.getString("mandatorId"),
                doc.getString("action"),
                doc.getString("revisionId"),
                doc.getString("previousChampionId"),
                doc.getString("details"),
                Instant.parse(doc.getString("createdAtIso"))
            ));
        }
        return entries;
    }

    private Document toDocument(ModelRevision revision) {
        String now = Instant.now().toString();
        return new Document("_id", revision.id())
            .append("mandatorId", revision.mandatorId())
            .append("modelKey", revision.key())
            .append("name", revision.name())
            .append("version", revision.version())
            .append("status", revision.status().name())
            .append("definitionJson", serializer.toJson(revision))
            .append("updatedAt", now);
    }
}
