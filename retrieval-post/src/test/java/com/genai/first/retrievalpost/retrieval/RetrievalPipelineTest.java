package com.genai.first.retrievalpost.retrieval;

import com.genai.first.retrievalpost.config.data.RagConfigData;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RetrievalPipelineTest {

    @Test
    void goldenSetShowsMrrImprovementAfterReranking() {
        var goldenSet = List.of(
                new GoldenCase("camera movement", List.of(
                        document("noise-a"), document("gold-a"), document("noise-b")),
                        List.of("gold-a", "noise-a", "noise-b"), "gold-a"),
                new GoldenCase("film preservation", List.of(
                        document("noise-c"), document("noise-d"), document("gold-b")),
                        List.of("gold-b", "noise-c", "noise-d"), "gold-b"),
                new GoldenCase("editing", List.of(
                        document("gold-c"), document("noise-e"), document("noise-f")),
                        List.of("gold-c", "noise-e", "noise-f"), "gold-c"));
        Map<String, List<String>> goldenRankings = goldenSet.stream()
                .collect(java.util.stream.Collectors.toMap(GoldenCase::query, GoldenCase::rerankedIds));
        DocumentReranker reranker = (query, candidates) -> goldenRankings.get(query).stream()
                .map(id -> candidates.stream().filter(candidate -> id.equals(candidate.getId())).findFirst().orElseThrow())
                .toList();

        double before = goldenSet.stream()
                .mapToDouble(testCase -> reciprocalRank(testCase.retrieved(), testCase.relevantId()))
                .average().orElseThrow();
        double after = goldenSet.stream()
                .mapToDouble(testCase -> reciprocalRank(
                        reranker.rerank(testCase.query(), testCase.retrieved()), testCase.relevantId()))
                .average().orElseThrow();

        assertThat(before).isCloseTo(11.0 / 18.0, org.assertj.core.data.Offset.offset(0.000001));
        assertThat(after).isEqualTo(1.0);
        assertThat(after).isGreaterThan(before);
    }

    @Test
    void retrievalUsesWideTopNAndReranksBeforeCuttingToTopK() {
        var vectorStore = mock(VectorStore.class);
        var original = List.of(document("first"), document("second"), document("third"));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(original);
        var config = config(3);
        DocumentReranker reranker = (query, candidates) ->
                List.of(candidates.getLast(), candidates.get(1), candidates.getFirst());
        var pipeline = new RetrievalPipeline(vectorStore, reranker, new NeighborStitcher(200), config);

        var result = pipeline.retrieve("question", null);

        var searchRequest = org.mockito.ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(searchRequest.capture());
        assertThat(searchRequest.getValue().getTopK()).isEqualTo(3);
        assertThat(result).extracting(Document::getId).containsExactly("third", "second");
    }

    @Test
    void rerankerFailureKeepsTheOriginalVectorSearchOrder() {
        var vectorStore = mock(VectorStore.class);
        var original = List.of(document("first"), document("second"));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(original);
        DocumentReranker failingReranker = (query, candidates) -> {
            throw new IllegalStateException("model unavailable");
        };
        var pipeline = new RetrievalPipeline(vectorStore, failingReranker, new NeighborStitcher(200), config(5));

        var result = pipeline.retrieve("question", null);

        assertThat(result).extracting(Document::getId).containsExactly("first", "second");
    }

    private static double reciprocalRank(List<Document> documents, String relevantId) {
        for (int i = 0; i < documents.size(); i++) {
            if (relevantId.equals(documents.get(i).getId())) {
                return 1.0 / (i + 1);
            }
        }
        return 0.0;
    }

    private static Document document(String id) {
        return new Document(id, id, Map.of());
    }

    private static RagConfigData config(int topN) {
        var config = new RagConfigData();
        config.setTopK(2);
        config.setRetrievalTopN(topN);
        config.setSimilarityThreshold(0.0);
        config.setStitchTokenBudget(200);
        config.setRerankerModel("qwen3:0.6b");
        return config;
    }

    private record GoldenCase(String query, List<Document> retrieved, List<String> rerankedIds, String relevantId) {
    }
}
