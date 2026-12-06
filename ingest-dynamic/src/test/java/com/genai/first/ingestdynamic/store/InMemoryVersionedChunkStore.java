package com.genai.first.ingestdynamic.store;

import com.genai.first.ingestdynamic.config.DynamicConstants;
import org.springframework.ai.document.Document;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * In-memory VersionedChunkStore with the same semantics as QdrantVersionedChunkStore (for tests).
 */
public class InMemoryVersionedChunkStore implements VersionedChunkStore {

    private final Map<String, Document> points = new LinkedHashMap<>();

    @Override
    public Optional<VersionInfo> findLatest(String docId) {
        return listVersions(docId).stream().filter(VersionInfo::latest).max(Comparator.comparingInt(VersionInfo::version));
    }

    @Override
    public void addVersion(String docId, List<EmbeddedChunk> chunks, String validFrom) {
        var newIds = chunks.stream().map(c -> c.document().getId()).toList();
        chunks.forEach(c -> points.put(c.document().getId(), c.document()));
        for (var id : List.copyOf(points.keySet())) {
            var doc = points.get(id);
            if (docId.equals(doc.getMetadata().get(DynamicConstants.DOC_ID))
                    && DynamicConstants.LATEST.equals(doc.getMetadata().get(DynamicConstants.IS_LATEST))
                    && !newIds.contains(id)) {
                Map<String, Object> metadata = new HashMap<>(doc.getMetadata());
                metadata.put(DynamicConstants.IS_LATEST, DynamicConstants.NOT_LATEST);
                metadata.put(DynamicConstants.VALID_TO, validFrom);
                points.put(id, new Document(id, doc.getText(), metadata));
            }
        }
    }

    @Override
    public List<VersionInfo> listVersions(String docId) {
        Map<Integer, List<Document>> byVersion = new TreeMap<>();
        chunks(docId).forEach(d -> byVersion.computeIfAbsent(
                (Integer) d.getMetadata().get(DynamicConstants.VERSION), v -> new ArrayList<>()).add(d));
        List<VersionInfo> versions = new ArrayList<>();
        byVersion.forEach((version, docs) -> {
            var meta = docs.get(0).getMetadata();
            versions.add(new VersionInfo(version,
                    DynamicConstants.LATEST.equals(meta.get(DynamicConstants.IS_LATEST)),
                    (String) meta.get(DynamicConstants.VALID_FROM),
                    (String) meta.get(DynamicConstants.VALID_TO),
                    (String) meta.get(DynamicConstants.FETCHED_AT),
                    (String) meta.get(DynamicConstants.SOURCE_URL),
                    (String) meta.get(DynamicConstants.CHECKSUM),
                    docs.size()));
        });
        return versions;
    }

    public List<Document> chunks(String docId) {
        return points.values().stream().filter(d -> docId.equals(d.getMetadata().get(DynamicConstants.DOC_ID))).toList();
    }

    public List<Document> all() {
        return List.copyOf(points.values());
    }
}
