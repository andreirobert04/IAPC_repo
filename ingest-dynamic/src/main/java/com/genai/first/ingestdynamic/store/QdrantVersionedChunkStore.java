package com.genai.first.ingestdynamic.store;

import com.genai.first.ingestdynamic.config.DynamicConstants;
import com.genai.first.ingestdynamic.exception.IngestionException;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.ValueFactory;
import io.qdrant.client.VectorsFactory;
import io.qdrant.client.WithPayloadSelectorFactory;
import io.qdrant.client.grpc.JsonWithInt;
import io.qdrant.client.grpc.Points;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Qdrant implementation of {@link VersionedChunkStore}. Points are written in Spring AI's format
 * (text in "doc_content", metadata as top-level payload fields), in the same collection as ingest-static,
 * so retrieval-post finds static and dynamic chunks with one search.
 */
@Component
public class QdrantVersionedChunkStore implements VersionedChunkStore {

    private static final String CONTENT_FIELD = "doc_content";
    private static final int SCROLL_LIMIT = 10_000;
    private static final List<String> VERSION_FIELDS = List.of(
            DynamicConstants.VERSION, DynamicConstants.IS_LATEST, DynamicConstants.VALID_FROM,
            DynamicConstants.VALID_TO, DynamicConstants.FETCHED_AT, DynamicConstants.SOURCE_URL,
            DynamicConstants.CHECKSUM);

    private final QdrantClient qdrantClient;
    private final String collectionName;

    public QdrantVersionedChunkStore(QdrantClient qdrantClient,
                                     @Value("${spring.ai.vectorstore.qdrant.collection-name}") String collectionName) {
        this.qdrantClient = qdrantClient;
        this.collectionName = collectionName;
    }

    @Override
    public Optional<VersionInfo> findLatest(String docId) {
        var latestChunks = Points.Filter.newBuilder()
                .addMust(ConditionFactory.matchKeyword(DynamicConstants.DOC_ID, docId))
                .addMust(ConditionFactory.matchKeyword(DynamicConstants.IS_LATEST, DynamicConstants.LATEST))
                .build();
        return group(scroll(latestChunks, docId)).stream()
                .max(Comparator.comparingInt(VersionInfo::version));
    }

    @Override
    public void addVersion(String docId, List<EmbeddedChunk> chunks, String validFrom) {
        List<Points.PointStruct> points = new ArrayList<>();
        List<Points.PointId> newIds = new ArrayList<>();
        for (var chunk : chunks) {
            var id = PointIdFactory.id(UUID.fromString(chunk.document().getId()));
            newIds.add(id);
            points.add(Points.PointStruct.newBuilder()
                    .setId(id)
                    .setVectors(VectorsFactory.vectors(chunk.embedding()))
                    .putAllPayload(toPayload(chunk))
                    .build());
        }

        var upsert = Points.PointsUpdateOperation.newBuilder()
                .setUpsert(Points.PointsUpdateOperation.PointStructList.newBuilder().addAllPoints(points).build())
                .build();

        // previous version(s): kept, but no longer the latest
        var previousLatest = Points.Filter.newBuilder()
                .addMust(ConditionFactory.matchKeyword(DynamicConstants.DOC_ID, docId))
                .addMust(ConditionFactory.matchKeyword(DynamicConstants.IS_LATEST, DynamicConstants.LATEST))
                .addMustNot(ConditionFactory.hasId(newIds))
                .build();
        Map<String, JsonWithInt.Value> retired = Map.of(
                DynamicConstants.IS_LATEST, ValueFactory.value(DynamicConstants.NOT_LATEST),
                DynamicConstants.VALID_TO, ValueFactory.value(validFrom));
        var markOld = Points.PointsUpdateOperation.newBuilder()
                .setSetPayload(Points.PointsUpdateOperation.SetPayload.newBuilder()
                        .putAllPayload(retired)
                        .setPointsSelector(Points.PointsSelector.newBuilder().setFilter(previousLatest).build())
                        .build())
                .build();

        try {
            // one request, applied in order: the new version is written, then the old one is retired
            qdrantClient.batchUpdateAsync(collectionName, List.of(upsert, markOld)).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestionException("Interrupted while storing a new version of " + docId, e);
        } catch (Exception e) {
            throw new IngestionException("Could not store a new version of " + docId + " in Qdrant", e);
        }
    }

    @Override
    public List<VersionInfo> listVersions(String docId) {
        var allChunks = Points.Filter.newBuilder()
                .addMust(ConditionFactory.matchKeyword(DynamicConstants.DOC_ID, docId))
                .build();
        return group(scroll(allChunks, docId));
    }

    private List<Points.RetrievedPoint> scroll(Points.Filter filter, String docId) {
        var request = Points.ScrollPoints.newBuilder()
                .setCollectionName(collectionName)
                .setFilter(filter)
                .setLimit(SCROLL_LIMIT)
                .setWithPayload(WithPayloadSelectorFactory.include(VERSION_FIELDS))
                .build();
        try {
            return qdrantClient.scrollAsync(request).get().getResultList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestionException("Interrupted while reading " + docId + " from Qdrant", e);
        } catch (Exception e) {
            throw new IngestionException("Could not read " + docId + " from Qdrant", e);
        }
    }

    /** one VersionInfo per version number, oldest first */
    private static List<VersionInfo> group(List<Points.RetrievedPoint> points) {
        Map<Integer, List<Map<String, JsonWithInt.Value>>> byVersion = new TreeMap<>();
        for (var point : points) {
            var payload = point.getPayloadMap();
            int version = (int) payload.getOrDefault(DynamicConstants.VERSION,
                    ValueFactory.value(DynamicConstants.INITIAL_VERSION)).getIntegerValue();
            byVersion.computeIfAbsent(version, v -> new ArrayList<>()).add(payload);
        }
        List<VersionInfo> versions = new ArrayList<>();
        byVersion.forEach((version, payloads) -> {
            var first = payloads.get(0);
            versions.add(new VersionInfo(version,
                    DynamicConstants.LATEST.equals(text(first, DynamicConstants.IS_LATEST)),
                    text(first, DynamicConstants.VALID_FROM),
                    text(first, DynamicConstants.VALID_TO),
                    text(first, DynamicConstants.FETCHED_AT),
                    text(first, DynamicConstants.SOURCE_URL),
                    text(first, DynamicConstants.CHECKSUM),
                    payloads.size()));
        });
        return versions;
    }

    private static String text(Map<String, JsonWithInt.Value> payload, String key) {
        var value = payload.get(key);
        return value == null || value.hasNullValue() ? null : value.getStringValue();
    }

    private Map<String, JsonWithInt.Value> toPayload(EmbeddedChunk chunk) {
        Map<String, JsonWithInt.Value> payload = new HashMap<>();
        payload.put(CONTENT_FIELD, ValueFactory.value(chunk.document().getText()));
        chunk.document().getMetadata().forEach((key, value) -> payload.put(key, toValue(value)));
        return payload;
    }

    private static JsonWithInt.Value toValue(Object value) {
        if (value == null) {
            return ValueFactory.nullValue();
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short) {
            return ValueFactory.value(((Number) value).longValue());
        }
        if (value instanceof Number number) {
            return ValueFactory.value(number.doubleValue());
        }
        if (value instanceof Boolean bool) {
            return ValueFactory.value(bool);
        }
        return ValueFactory.value(String.valueOf(value));
    }
}
