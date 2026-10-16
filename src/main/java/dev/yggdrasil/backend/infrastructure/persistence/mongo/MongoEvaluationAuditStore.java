package dev.yggdrasil.backend.infrastructure.persistence.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Accumulators;
import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import dev.yggdrasil.backend.domain.EvaluationAuditDetail;
import dev.yggdrasil.backend.domain.EvaluationAuditEntry;
import dev.yggdrasil.backend.domain.EvaluationAuditStore;
import dev.yggdrasil.backend.domain.EvaluationAuditWriteItem;
import dev.yggdrasil.backend.domain.MandatorDecisionSummary;
import dev.yggdrasil.core.engine.EvaluationResult;
import dev.yggdrasil.core.serialization.ModelSerializer;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Repository
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "MONGODB")
public class MongoEvaluationAuditStore implements EvaluationAuditStore {

    private final MongoCollection<Document> collection;
    private final ModelSerializer serializer;
    private final AtomicLong sequence = new AtomicLong(System.currentTimeMillis());

    public MongoEvaluationAuditStore(MongoDatabase database, ModelSerializer serializer) {
        this.collection = database.getCollection("evaluation_audit");
        this.serializer = serializer;
    }

    @Override
    public void record(EvaluationResult result, boolean includeTrace) {
        collection.insertOne(toAuditDocument(result, includeTrace, Instant.now()));
    }

    @Override
    public void recordBatch(List<EvaluationAuditWriteItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        List<Document> documents = new ArrayList<>(items.size());
        for (EvaluationAuditWriteItem item : items) {
            if (item != null) {
                documents.add(toAuditDocument(item.result(), item.includeTrace(), now));
            }
        }
        if (!documents.isEmpty()) {
            collection.insertMany(documents);
        }
    }

    private Document toAuditDocument(EvaluationResult result, boolean includeTrace, Instant now) {
        Document doc = new Document("sequenceId", sequence.incrementAndGet())
            .append("eventId", result.eventId())
            .append("mandatorId", result.mandatorId())
            .append("revisionId", result.revisionId())
            .append("revisionKey", result.revisionKey())
            .append("revisionVersion", result.revisionVersion())
            .append("decision", result.decision() == null ? "<NONE>" : result.decision())
            .append("score", result.score())
            .append("reasonCodes", new ArrayList<>(result.reasonCodes()))
            .append("durationMicros", result.totalDurationMicros())
            .append("evaluatedAtIso", now.toString())
            .append("evaluatedAtEpochMillis", now.toEpochMilli());
        if (includeTrace) {
            doc.append("evaluationResultJson", serializer.toJson(result));
        }
        return doc;
    }

    @Override
    public List<EvaluationAuditEntry> findRecent(String mandatorId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        List<EvaluationAuditEntry> results = new ArrayList<>();
        for (Document doc : collection.find(Filters.eq("mandatorId", mandatorId))
            .sort(Sorts.descending("evaluatedAtEpochMillis"))
            .limit(safeLimit)) {
            results.add(toEntry(doc));
        }
        return results;
    }

    @Override
    public Optional<EvaluationAuditDetail> findDetailById(String mandatorId, long auditId) {
        Document doc = collection.find(Filters.and(
            Filters.eq("mandatorId", mandatorId),
            Filters.eq("sequenceId", auditId)
        )).first();
        if (doc == null) {
            return Optional.empty();
        }
        String traceJson = doc.getString("evaluationResultJson");
        EvaluationResult evaluationResult = (traceJson == null || traceJson.isBlank())
            ? null
            : serializer.jsonMapper().readValue(traceJson, EvaluationResult.class);
        return Optional.of(new EvaluationAuditDetail(toEntry(doc), evaluationResult));
    }

    @Override
    public MandatorDecisionSummary summarizeByMandator(String mandatorId) {
        Map<String, Long> decisionCounts = new LinkedHashMap<>();
        long total = 0L;
        double weightedLatency = 0.0;

        for (Document agg : collection.aggregate(List.of(
            Aggregates.match(Filters.eq("mandatorId", mandatorId)),
            Aggregates.group(
                "$decision",
                Accumulators.sum("count", 1L),
                Accumulators.avg("averageDurationMicros", "$durationMicros")
            ),
            Aggregates.sort(Sorts.descending("count"))
        ))) {
            String decision = agg.getString("_id");
            long count = agg.get("count", Number.class).longValue();
            Number avgNum = agg.get("averageDurationMicros", Number.class);
            double avg = avgNum == null ? 0.0 : avgNum.doubleValue();
            decisionCounts.put(decision == null ? "<NONE>" : decision, count);
            total += count;
            weightedLatency += avg * count;
        }

        double overallAvg = total == 0 ? 0.0 : weightedLatency / total;
        return new MandatorDecisionSummary(mandatorId, total, overallAvg, decisionCounts);
    }

    private EvaluationAuditEntry toEntry(Document doc) {
        List<String> codes = doc.getList("reasonCodes", String.class);
        String traceJson = doc.getString("evaluationResultJson");
        return new EvaluationAuditEntry(
            doc.getLong("sequenceId"),
            doc.getString("eventId"),
            doc.getString("mandatorId"),
            doc.getString("revisionId"),
            doc.getString("revisionKey"),
            doc.getInteger("revisionVersion", 0),
            doc.getString("decision"),
            doc.getDouble("score"),
            codes == null ? List.of() : codes,
            doc.getLong("durationMicros"),
            Instant.parse(doc.getString("evaluatedAtIso")),
            traceJson != null && !traceJson.isBlank()
        );
    }
}
