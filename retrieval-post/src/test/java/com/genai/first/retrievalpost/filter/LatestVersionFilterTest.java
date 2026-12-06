package com.genai.first.retrievalpost.filter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionTextParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Story 2, Task 2 - two versions of the same document are stored; a default query returns only the latest one,
 * a query with an explicit version returns the older content.
 */
class LatestVersionFilterTest {

    private static final String DOC_ID = "4b0c6f3e-0000-0000-0000-000000000001";

    private SimpleVectorStore vectorStore;

    @BeforeEach
    void setUp() {
        vectorStore = SimpleVectorStore.builder(new ConstantEmbeddingModel()).build();
        vectorStore.add(List.of(
                // old version, kept by ingest-dynamic with is_latest = false
                new Document("10000000-0000-0000-0000-000000000001", "Passwords must be rotated every 90 days.",
                        Map.of("doc_id", DOC_ID, "version", 1, "is_latest", "false",
                                "valid_from", "2026-11-01T10:00:00Z", "valid_to", "2026-12-01T10:00:00Z")),
                // new version
                new Document("10000000-0000-0000-0000-000000000002", "Passwords are only changed when compromised.",
                        Map.of("doc_id", DOC_ID, "version", 2, "is_latest", "true",
                                "valid_from", "2026-12-01T10:00:00Z")),
                // chunk from ingest-static: no is_latest field, must still be found
                new Document("10000000-0000-0000-0000-000000000003", "Backups run every night.",
                        Map.of("doc_id", "static-doc", "version", 1, "source", "backup_policy.pdf"))));
    }

    @Test
    void defaultQueryReturnsOnlyTheLatestVersionAndStaticChunks() {
        var texts = search(LatestVersionFilter.apply(null));

        assertThat(texts).containsExactlyInAnyOrder(
                "Passwords are only changed when compromised.",
                "Backups run every night.");
    }

    @Test
    void queryWithExplicitVersionReturnsTheOlderContent() {
        var filter = LatestVersionFilter.apply("doc_id == '" + DOC_ID + "' AND version == 1");

        assertThat(search(filter)).containsExactly("Passwords must be rotated every 90 days.");
    }

    @Test
    void userFilterWithoutVersionIsCombinedWithLatestOnly() {
        var filter = LatestVersionFilter.apply("doc_id == '" + DOC_ID + "'");

        assertThat(filter.type()).isEqualTo(Filter.ExpressionType.AND);
        assertThat(filter.right()).isEqualTo(LatestVersionFilter.latestOnly());
        assertThat(search(filter)).containsExactly("Passwords are only changed when compromised.");
    }

    @Test
    void versionInsideAValueIsNotTreatedAsAVersionFilter() {
        var parser = new FilterExpressionTextParser();
        assertThat(LatestVersionFilter.references(parser.parse("source == 'version 2.pdf'"), "version")).isFalse();
        assertThat(LatestVersionFilter.references(parser.parse("version >= 2"), "version")).isTrue();
        assertThat(LatestVersionFilter.references(parser.parse("source == 'a' AND version IN [1, 2]"), "version")).isTrue();
    }

    @Test
    void parenthesisedGroupsAreRemovedBecauseTheQdrantConverterIgnoresThem() {
        var filter = LatestVersionFilter.apply("(source == 'a.pdf' OR source == 'b.pdf') AND page >= 1");

        assertThat(containsGroup(filter)).isFalse();
        // the precedence is kept by the tree: (OR) AND page, then AND latest
        var user = (Filter.Expression) filter.left();
        assertThat(user.type()).isEqualTo(Filter.ExpressionType.AND);
        assertThat(((Filter.Expression) user.left()).type()).isEqualTo(Filter.ExpressionType.OR);
    }

    private static boolean containsGroup(Filter.Operand operand) {
        if (operand instanceof Filter.Group) {
            return true;
        }
        if (operand instanceof Filter.Expression e) {
            return containsGroup(e.left()) || (e.right() != null && containsGroup(e.right()));
        }
        return false;
    }

    private List<String> search(Filter.Expression filter) {
        return vectorStore.similaritySearch(SearchRequest.builder()
                        .query("password rotation")
                        .topK(10)
                        .similarityThreshold(0.0)
                        .filterExpression(filter)
                        .build())
                .stream().map(Document::getText).toList();
    }

    /** every text gets the same vector, so only the filter decides what is returned */
    private static class ConstantEmbeddingModel implements EmbeddingModel {

        private static final float[] VECTOR = {0.1f, 0.2f, 0.3f};

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> embeddings = new ArrayList<>();
            for (int i = 0; i < request.getInstructions().size(); i++) {
                embeddings.add(new Embedding(VECTOR.clone(), i));
            }
            return new EmbeddingResponse(embeddings);
        }

        @Override
        public float[] embed(Document document) {
            return VECTOR.clone();
        }
    }
}
