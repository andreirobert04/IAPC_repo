package com.genai.first.ingestdynamic.service;

import com.genai.first.ingestdynamic.chunking.DocumentIds;
import com.genai.first.ingestdynamic.chunking.OverlappingTextSplitter;
import com.genai.first.ingestdynamic.config.DynamicConstants;
import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;
import com.genai.first.ingestdynamic.config.SourceType;
import com.genai.first.ingestdynamic.exception.IngestionException;
import com.genai.first.ingestdynamic.source.DocumentFetcher;
import com.genai.first.ingestdynamic.source.FetchedDocument;
import com.genai.first.ingestdynamic.store.InMemoryVersionedChunkStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Story 2, Task 1 (internet sources) and Task 2 (versioning).
 */
class DynamicIngestionServiceTest {

    private static final String PAGE_URL = "https://example.org/security/password-policy";
    private static final String PDF_URL = "https://example.org/docs/framework.pdf";
    private static final String REPO_DOC_URL = "https://github.com/acme/handbook/blob/main/docs/logging.md";
    private static final String REPO_KEY = "github:acme/handbook/docs/logging.md";

    private static final Instant DAY_1 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant DAY_2 = Instant.parse("2026-12-05T10:00:00Z");

    private final InMemoryVersionedChunkStore store = new InMemoryVersionedChunkStore();
    private final FakeFetcher fetcher = new FakeFetcher();
    private final EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
    private final AtomicReference<Instant> now = new AtomicReference<>(DAY_1);

    @BeforeEach
    void setUp() {
        when(embeddingModel.embed(anyList())).thenAnswer(invocation ->
                ((List<?>) invocation.getArgument(0)).stream().map(text -> new float[]{0.1f, 0.2f, 0.3f}).toList());
        fetcher.put(PAGE_URL, doc(PAGE_URL, PAGE_URL, SourceType.WEB_PAGE, "Passwords must be rotated every 90 days."));
        fetcher.put(PDF_URL, new FetchedDocument(PDF_URL, PDF_URL, SourceType.REMOTE_PDF, "Framework", List.of(
                new FetchedDocument.Page(1, "Govern: the organization's cybersecurity risk strategy is established."),
                new FetchedDocument.Page(2, "Identify: assets and risks are understood and documented."))));
        fetcher.put("acme/handbook", doc(REPO_KEY, REPO_DOC_URL, SourceType.GITHUB_REPO,
                "Log authentication failures and access control failures."));
    }

    private DynamicIngestionService service() {
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        return new DynamicIngestionService(fetcher, store, embeddingModel,
                new OverlappingTextSplitter(400, 50, 20), new DynamicIngestionProperties(), "test-embedding-model", clock);
    }

    // ---------- Task 1: internet sources ----------

    @Test
    void webPageRemotePdfAndRepositoryDocsAreIngestedWithSourceUrlAndFetchDate() {
        var report = service().ingest(List.of(web(PAGE_URL), pdf(PDF_URL), repo("acme/handbook")));

        assertThat(report.getNewCount()).isEqualTo(3);
        assertThat(report.getFailedCount()).isZero();

        var pageChunk = store.chunks(DocumentIds.docId(PAGE_URL)).get(0).getMetadata();
        assertThat(pageChunk)
                .containsEntry(DynamicConstants.SOURCE_URL, PAGE_URL)
                .containsEntry(DynamicConstants.SOURCE_TYPE, "web-page")
                .containsEntry(DynamicConstants.FETCHED_AT, DAY_1.toString())
                .containsEntry(DynamicConstants.INGEST_ORIGIN, DynamicConstants.DYNAMIC_ORIGIN)
                .containsEntry(DynamicConstants.DOC_TYPE, "web-page"); // no doc-type configured -> source type

        var pdfChunks = store.chunks(DocumentIds.docId(PDF_URL));
        assertThat(pdfChunks).extracting(d -> d.getMetadata().get(DynamicConstants.PAGE)).containsExactly(1, 2);
        assertThat(pdfChunks).allSatisfy(d -> assertThat(d.getMetadata())
                .containsEntry(DynamicConstants.SOURCE_TYPE, "remote-pdf")
                .containsKey(DynamicConstants.FETCHED_AT));

        var repoChunk = store.chunks(DocumentIds.docId(REPO_KEY)).get(0).getMetadata();
        assertThat(repoChunk)
                .containsEntry(DynamicConstants.SOURCE_URL, REPO_DOC_URL)
                .containsEntry(DynamicConstants.SOURCE_TYPE, "github-repo");
    }

    @Test
    void oneFailedSourceIsLoggedAndDoesNotStopTheBatch() {
        var broken = web("https://unreachable.example.invalid/page");

        var report = service().ingest(List.of(web(PAGE_URL), broken, pdf(PDF_URL)));

        assertThat(report.getNewCount()).isEqualTo(2);
        assertThat(report.getFailedCount()).isEqualTo(1);
        var failed = report.documents().stream().filter(d -> d.status() == IngestionStatus.FAILED).findFirst().orElseThrow();
        assertThat(failed.source()).contains("unreachable.example.invalid");
        assertThat(failed.error()).contains("Could not fetch");
        // the source after the failed one was still ingested
        assertThat(store.chunks(DocumentIds.docId(PDF_URL))).isNotEmpty();
    }

    @Test
    void unchangedSourceIsSkipped() {
        var service = service();
        service.ingest(List.of(web(PAGE_URL)));
        int chunksBefore = store.all().size();

        var report = service.ingest(List.of(web(PAGE_URL)));

        assertThat(report.getUnchangedCount()).isEqualTo(1);
        assertThat(store.all()).hasSize(chunksBefore);
    }

    @Test
    void configuredDocTypeIsStoredOnEveryChunk() {
        var source = web(PAGE_URL);
        source.setDocType("history");

        service().ingest(List.of(source));

        assertThat(store.chunks(DocumentIds.docId(PAGE_URL)))
                .allSatisfy(d -> assertThat(d.getMetadata()).containsEntry(DynamicConstants.DOC_TYPE, "history"));
    }

    // ---------- Task 2: versioning ----------

    @Test
    void newVersionKeepsOldChunksMarkedNotLatestWithValidFrom() {
        var service = service();
        service.ingest(List.of(web(PAGE_URL)));

        now.set(DAY_2);
        fetcher.put(PAGE_URL, doc(PAGE_URL, PAGE_URL, SourceType.WEB_PAGE, "Passwords are only changed when compromised."));
        var report = service.ingest(List.of(web(PAGE_URL)));

        assertThat(report.getNewVersionCount()).isEqualTo(1);
        var docId = DocumentIds.docId(PAGE_URL);
        var versions = store.listVersions(docId);
        assertThat(versions).hasSize(2);

        var v1 = versions.get(0);
        assertThat(v1.version()).isEqualTo(1);
        assertThat(v1.latest()).isFalse();
        assertThat(v1.validFrom()).isEqualTo(DAY_1.toString());
        assertThat(v1.validTo()).isEqualTo(DAY_2.toString());

        var v2 = versions.get(1);
        assertThat(v2.version()).isEqualTo(2);
        assertThat(v2.latest()).isTrue();
        assertThat(v2.validFrom()).isEqualTo(DAY_2.toString());
        assertThat(v2.validTo()).isNull();

        // the old content is still stored, next to the new one
        assertThat(store.chunks(docId)).extracting(Document::getText).containsExactlyInAnyOrder(
                "Passwords must be rotated every 90 days.",
                "Passwords are only changed when compromised.");
    }

    @Test
    void defaultQueryReturnsLatestAndExplicitVersionReturnsOlderContent() {
        var service = service();
        service.ingest(List.of(web(PAGE_URL)));
        now.set(DAY_2);
        fetcher.put(PAGE_URL, doc(PAGE_URL, PAGE_URL, SourceType.WEB_PAGE, "Passwords are only changed when compromised."));
        service.ingest(List.of(web(PAGE_URL)));

        // same rules as retrieval-post: default "is_latest != 'false'", explicit "version == N"
        var latest = store.all().stream()
                .filter(d -> !DynamicConstants.NOT_LATEST.equals(d.getMetadata().get(DynamicConstants.IS_LATEST)))
                .map(Document::getText).toList();
        var version1 = store.all().stream()
                .filter(d -> Integer.valueOf(1).equals(d.getMetadata().get(DynamicConstants.VERSION)))
                .map(Document::getText).toList();

        assertThat(latest).containsExactly("Passwords are only changed when compromised.");
        assertThat(version1).containsExactly("Passwords must be rotated every 90 days.");
    }

    @Test
    void repositoryDocOnAnotherBranchIsANewVersionOfTheSameDocument() {
        var service = service();
        service.ingest(List.of(repo("acme/handbook")));
        fetcher.put("acme/handbook", doc(REPO_KEY, REPO_DOC_URL.replace("/main/", "/v2/"), SourceType.GITHUB_REPO,
                "Log authentication failures, access control failures and input validation failures."));

        service.ingest(List.of(repo("acme/handbook")));

        var versions = store.listVersions(DocumentIds.docId(REPO_KEY));
        assertThat(versions).extracting(v -> v.version() + ":" + v.latest()).containsExactly("1:false", "2:true");
        assertThat(versions.get(1).sourceUrl()).contains("/v2/");
    }

    // ---------- helpers ----------

    private static FetchedDocument doc(String key, String url, SourceType type, String text) {
        return new FetchedDocument(key, url, type, "Title", List.of(new FetchedDocument.Page(1, text)));
    }

    private static DynamicIngestionProperties.Source web(String url) {
        var source = new DynamicIngestionProperties.Source();
        source.setType(SourceType.WEB_PAGE);
        source.setUrl(url);
        return source;
    }

    private static DynamicIngestionProperties.Source pdf(String url) {
        var source = web(url);
        source.setType(SourceType.REMOTE_PDF);
        return source;
    }

    private static DynamicIngestionProperties.Source repo(String repo) {
        var source = new DynamicIngestionProperties.Source();
        source.setType(SourceType.GITHUB_REPO);
        source.setRepo(repo);
        source.setPath("docs");
        return source;
    }

    /** returns prepared documents; an unknown URL behaves like a network failure */
    private static class FakeFetcher implements DocumentFetcher {

        private final Map<String, FetchedDocument> documents = new HashMap<>();

        void put(String key, FetchedDocument document) {
            documents.put(key, document);
        }

        @Override
        public List<FetchedDocument> fetch(DynamicIngestionProperties.Source source) {
            var key = source.getType() == SourceType.GITHUB_REPO ? source.getRepo() : source.getUrl();
            var document = documents.get(key);
            if (document == null) {
                throw new IngestionException("Could not fetch " + key + ": connection refused");
            }
            return List.of(document);
        }
    }
}
