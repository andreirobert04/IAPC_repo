package com.genai.first.retrievalpost.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.genai.first.retrievalpost.config.data.RagConfigData;
import com.genai.first.retrievalpost.retrieval.DocumentReranker;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RerankEvaluationServiceTest {

    private final VectorStore vectorStore = mock(VectorStore.class);

    private static RagConfigData config() {
        var config = new RagConfigData();
        config.setTopK(2);
        config.setRetrievalTopN(3);
        config.setRerankerModel("test-model");
        return config;
    }

    private static Document chunk(String id, String source) {
        return new Document(id, "text " + id, Map.of("source", source));
    }

    @Test
    void reportsMrrAndRecallBeforeAndAfterReranking() {
        // the relevant source is 3rd in vector order (outside top-2) and moved to 1st by the reranker
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                chunk("a", "other"), chunk("b", "other"), chunk("c", "gold")));
        DocumentReranker reranker = (query, candidates) ->
                List.of(candidates.get(2), candidates.get(0), candidates.get(1));
        var service = new RerankEvaluationService(vectorStore, reranker, config(), new ObjectMapper());

        var report = service.evaluate(List.of(new RerankEvaluationService.GoldenCase("q", "gold")));

        assertThat(report.vectorMrr()).isZero();
        assertThat(report.rerankedMrr()).isEqualTo(1.0);
        assertThat(report.vectorRecall()).isZero();
        assertThat(report.rerankedRecall()).isEqualTo(1.0);
        assertThat(report.rerankerFailures()).isZero();
        assertThat(report.cases().get(0).rerankedRank()).isEqualTo(1);
    }

    @Test
    void rerankerFailureIsCountedAndKeepsTheVectorOrder() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                chunk("a", "gold"), chunk("b", "other")));
        DocumentReranker failing = (query, candidates) -> {
            throw new IllegalStateException("model down");
        };
        var service = new RerankEvaluationService(vectorStore, failing, config(), new ObjectMapper());

        var report = service.evaluate(List.of(new RerankEvaluationService.GoldenCase("q", "gold")));

        assertThat(report.rerankerFailures()).isEqualTo(1);
        assertThat(report.vectorMrr()).isEqualTo(report.rerankedMrr()).isEqualTo(1.0);
        assertThat(report.cases().get(0).error()).contains("model down");
    }

    @Test
    void aChunkFromAnyOfTheListedSourcesCountsAsRelevant() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                chunk("a", "other"), chunk("b", "book.pdf")));
        var service = new RerankEvaluationService(vectorStore, (q, c) -> c, config(), new ObjectMapper());

        var report = service.evaluate(List.of(
                new RerankEvaluationService.GoldenCase("q", null, List.of("wiki-page", "book.pdf"))));

        assertThat(report.cases().get(0).vectorRank()).isEqualTo(2);
        assertThat(report.vectorMrr()).isEqualTo(0.5);
    }

    @Test
    void hardGoldenSetIsLabelledToo() {
        var service = new RerankEvaluationService(vectorStore, (q, c) -> c, config(), new ObjectMapper());

        assertThat(service.loadGoldenSet(RerankEvaluationService.HARD_SET))
                .hasSizeGreaterThanOrEqualTo(10)
                .allSatisfy(c -> assertThat(c.sources()).isNotEmpty());
    }

    @Test
    void goldenSetFileHasAtLeastTenLabelledQuestions() {
        var service = new RerankEvaluationService(vectorStore, (q, c) -> c, config(), new ObjectMapper());

        assertThat(service.loadGoldenSet())
                .hasSizeGreaterThanOrEqualTo(10)
                .allSatisfy(c -> {
                    assertThat(c.query()).isNotBlank();
                    assertThat(c.sources()).isNotEmpty();
                });
    }
}
