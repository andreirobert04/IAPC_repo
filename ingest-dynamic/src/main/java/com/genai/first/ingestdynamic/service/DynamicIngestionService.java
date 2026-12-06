package com.genai.first.ingestdynamic.service;

import com.genai.first.ingestdynamic.chunking.DocumentIds;
import com.genai.first.ingestdynamic.chunking.OverlappingTextSplitter;
import com.genai.first.ingestdynamic.config.DynamicConstants;
import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;
import com.genai.first.ingestdynamic.config.SourceType;
import com.genai.first.ingestdynamic.source.DocumentFetcher;
import com.genai.first.ingestdynamic.source.FetchedDocument;
import com.genai.first.ingestdynamic.source.HttpDocumentFetcher;
import com.genai.first.ingestdynamic.store.EmbeddedChunk;
import com.genai.first.ingestdynamic.store.VersionInfo;
import com.genai.first.ingestdynamic.store.VersionedChunkStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Story 2 - ingestion of internet sources (Task 1) with versioning (Task 2).
 * <ol>
 *     <li>every configured source is fetched and cleaned; a failing source is logged and the batch continues;</li>
 *     <li>the cleaned text is chunked like in ingest-static and embedded;</li>
 *     <li>same checksum as the latest version: skipped; otherwise a NEW version is added and the previous
 *     one is kept with is_latest = false (retrieval-post only returns is_latest chunks by default).</li>
 * </ol>
 */
@Slf4j
@Service
public class DynamicIngestionService {

    private final DocumentFetcher fetcher;
    private final VersionedChunkStore store;
    private final EmbeddingModel embeddingModel;
    private final OverlappingTextSplitter splitter;
    private final DynamicIngestionProperties properties;
    private final String embeddingModelName;
    private final Clock clock;

    public DynamicIngestionService(DocumentFetcher fetcher,
                                   VersionedChunkStore store,
                                   EmbeddingModel embeddingModel,
                                   OverlappingTextSplitter splitter,
                                   DynamicIngestionProperties properties,
                                   @Value("${spring.ai.ollama.embedding.options.model:unknown}") String embeddingModelName,
                                   Clock clock) {
        this.fetcher = fetcher;
        this.store = store;
        this.embeddingModel = embeddingModel;
        this.splitter = splitter;
        this.properties = properties;
        this.embeddingModelName = embeddingModelName;
        this.clock = clock;
    }

    /** ingests every source from app.dynamic.sources */
    public BatchReport ingestAll() {
        return ingest(properties.getSources());
    }

    public BatchReport ingest(List<DynamicIngestionProperties.Source> sources) {
        String startedAt = Instant.now(clock).toString();
        log.info("Dynamic ingestion started: {} source(s)", sources.size());
        List<DocumentResult> results = new ArrayList<>();
        for (var source : sources) {
            results.addAll(ingestSource(source));
        }
        var report = new BatchReport(startedAt, results);
        log.info("Dynamic ingestion finished: {} new, {} new version, {} unchanged, {} failed",
                report.getNewCount(), report.getNewVersionCount(), report.getUnchangedCount(), report.getFailedCount());
        return report;
    }

    public List<VersionInfo> versions(String sourceKey) {
        return store.listVersions(DocumentIds.docId(sourceKey));
    }

    private List<DocumentResult> ingestSource(DynamicIngestionProperties.Source source) {
        String name = HttpDocumentFetcher.describe(source);
        List<FetchedDocument> documents;
        try {
            documents = fetcher.fetch(source);
        } catch (Exception e) {
            // one failed source must not stop the batch
            log.error("Source FAILED and skipped: {} - {}", name, e.getMessage());
            return List.of(DocumentResult.failed(name, e.getMessage()));
        }
        List<DocumentResult> results = new ArrayList<>();
        for (var document : documents) {
            try {
                results.add(ingestDocument(document, source.getDocType()));
            } catch (Exception e) {
                log.error("Document FAILED and skipped: {} - {}", document.sourceUrl(), e.getMessage());
                results.add(DocumentResult.failed(document.sourceUrl(), e.getMessage()));
            }
        }
        return results;
    }

    DocumentResult ingestDocument(FetchedDocument document, String docType) {
        String docId = DocumentIds.docId(document.sourceKey());
        String checksum = sha256(document.fullText());
        Optional<VersionInfo> latest = store.findLatest(docId);

        if (latest.isPresent() && checksum.equals(latest.get().checksum())) {
            log.info("Unchanged (same checksum), skipped: {} v{}", document.sourceUrl(), latest.get().version());
            return new DocumentResult(document.sourceUrl(), docId, IngestionStatus.UNCHANGED,
                    latest.get().version(), latest.get().chunks(), null);
        }

        int version = latest.map(v -> v.version() + 1).orElse(DynamicConstants.INITIAL_VERSION);
        String now = Instant.now(clock).toString();
        List<Document> chunks = buildChunks(document, docId, version, checksum, now, docType);
        if (chunks.isEmpty()) {
            throw new IllegalStateException("No chunks produced from " + document.sourceUrl());
        }

        List<float[]> vectors = embeddingModel.embed(chunks.stream().map(Document::getText).toList());
        List<EmbeddedChunk> embedded = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            embedded.add(new EmbeddedChunk(chunks.get(i), vectors.get(i)));
        }
        store.addVersion(docId, embedded, now);

        var status = latest.isPresent() ? IngestionStatus.NEW_VERSION : IngestionStatus.NEW;
        if (status == IngestionStatus.NEW_VERSION) {
            log.info("New version: {} v{} -> v{} ({} chunks, v{} kept with is_latest=false)",
                    document.sourceUrl(), latest.get().version(), version, chunks.size(), latest.get().version());
        } else {
            log.info("Ingested: {} v{} ({} chunks)", document.sourceUrl(), version, chunks.size());
        }
        return new DocumentResult(document.sourceUrl(), docId, status, version, chunks.size(), null);
    }

    List<Document> buildChunks(FetchedDocument document, String docId, int version, String checksum, String now,
                               String docType) {
        String topic = docType == null || docType.isBlank() ? typeName(document.type()) : docType.strip();
        List<Document> chunks = new ArrayList<>();
        int chunkIndex = 0;
        for (var page : document.pages()) {
            for (String text : splitter.split(page.text())) {
                Map<String, Object> metadata = new HashMap<>();
                metadata.put(DynamicConstants.DOC_ID, docId);
                metadata.put(DynamicConstants.VERSION, version);
                metadata.put(DynamicConstants.SOURCE, document.sourceUrl());
                metadata.put(DynamicConstants.SOURCE_URL, document.sourceUrl());
                metadata.put(DynamicConstants.SOURCE_TYPE, typeName(document.type()));
                metadata.put(DynamicConstants.DOC_TYPE, topic);
                metadata.put(DynamicConstants.TITLE, document.title() == null ? "" : document.title());
                metadata.put(DynamicConstants.PAGE, page.number());
                metadata.put(DynamicConstants.CHUNK_INDEX, chunkIndex);
                metadata.put(DynamicConstants.CHECKSUM, checksum);
                metadata.put(DynamicConstants.EMBEDDING_MODEL, embeddingModelName);
                metadata.put(DynamicConstants.FETCHED_AT, now);
                metadata.put(DynamicConstants.VALID_FROM, now);
                metadata.put(DynamicConstants.IS_LATEST, DynamicConstants.LATEST);
                metadata.put(DynamicConstants.INGEST_ORIGIN, DynamicConstants.DYNAMIC_ORIGIN);
                chunks.add(new Document(DocumentIds.chunkId(docId, version, chunkIndex), text, metadata));
                chunkIndex++;
            }
        }
        return chunks;
    }

    static String typeName(SourceType type) {
        return type.kebabName();
    }

    static String sha256(String text) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
