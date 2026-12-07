package com.genai.first.retrievalpost.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.genai.first.retrievalpost.config.data.RagConfigData;
import com.genai.first.retrievalpost.filter.LatestVersionFilter;
import com.genai.first.retrievalpost.retrieval.DocumentReranker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Story 4, Task 1 - live evaluation of the reranker on a labelled golden set.
 * For every question: vector search returns the top-N candidates, the reranker reorders them, and the rank of the
 * first chunk from the expected source within the top-K is compared before and after reranking (MRR@k, recall@k).
 */
@Slf4j
@Service
public class RerankEvaluationService {

    public static final String GOLDEN_SET = "eval/rerank-golden-set.json";
    /** questions that do not name the film or source, so the right chunk is not always the top vector hit */
    public static final String HARD_SET = "eval/rerank-golden-set-hard.json";

    private final VectorStore vectorStore;
    private final DocumentReranker reranker;
    private final RagConfigData ragConfigData;
    private final ObjectMapper objectMapper;

    public RerankEvaluationService(VectorStore vectorStore, DocumentReranker reranker,
                                   RagConfigData ragConfigData, ObjectMapper objectMapper) {
        this.vectorStore = vectorStore;
        this.reranker = reranker;
        this.ragConfigData = ragConfigData;
        this.objectMapper = objectMapper;
    }

    /**
     * One labelled question. {@code relevantSources} lists every source that answers it (e.g. a Wikipedia page and
     * the course book); {@code relevantSource} is the short form for a single source.
     */
    public record GoldenCase(String query, String relevantSource, List<String> relevantSources) {

        public GoldenCase(String query, String relevantSource) {
            this(query, relevantSource, null);
        }

        public List<String> sources() {
            List<String> all = new ArrayList<>();
            if (relevantSource != null && !relevantSource.isBlank()) {
                all.add(relevantSource);
            }
            if (relevantSources != null) {
                all.addAll(relevantSources);
            }
            return all;
        }
    }

    public RerankEvaluationReport evaluate() {
        return evaluate(loadGoldenSet(GOLDEN_SET));
    }

    /** set = "default" or "hard" */
    public RerankEvaluationReport evaluate(String set) {
        return evaluate(loadGoldenSet("hard".equalsIgnoreCase(set) ? HARD_SET : GOLDEN_SET));
    }

    public RerankEvaluationReport evaluate(List<GoldenCase> goldenSet) {
        int topK = Math.max(1, ragConfigData.getTopK());
        int topN = Math.max(topK, ragConfigData.getRetrievalTopN());
        List<RerankEvaluationReport.CaseResult> results = new ArrayList<>();
        double vectorMrr = 0;
        double rerankedMrr = 0;
        double vectorRecall = 0;
        double rerankedRecall = 0;
        long latencySum = 0;
        int failures = 0;

        for (GoldenCase goldenCase : goldenSet) {
            List<Document> candidates = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(goldenCase.query())
                    .topK(topN)
                    .similarityThreshold(ragConfigData.getSimilarityThreshold())
                    .filterExpression(LatestVersionFilter.latestOnly())
                    .build());
            if (candidates == null) {
                candidates = List.of();
            }
            int vectorRank = RankingMetrics.firstRelevantRank(candidates, goldenCase.sources(), topK);

            List<Document> reranked = candidates;
            String error = null;
            long start = System.nanoTime();
            try {
                reranked = reranker.rerank(goldenCase.query(), candidates);
            } catch (RuntimeException e) {
                failures++;
                error = e.getMessage();   // same fallback as the pipeline: keep the vector-search order
            }
            long latencyMs = (System.nanoTime() - start) / 1_000_000;
            int rerankedRank = RankingMetrics.firstRelevantRank(reranked, goldenCase.sources(), topK);

            vectorMrr += RankingMetrics.reciprocalRank(vectorRank);
            rerankedMrr += RankingMetrics.reciprocalRank(rerankedRank);
            vectorRecall += RankingMetrics.recall(vectorRank);
            rerankedRecall += RankingMetrics.recall(rerankedRank);
            latencySum += latencyMs;
            results.add(new RerankEvaluationReport.CaseResult(goldenCase.query(), String.join(" | ", goldenCase.sources()),
                    vectorRank, rerankedRank, latencyMs, error));
            log.info("Rerank eval: query=\"{}\" vector_rank={} reranked_rank={} latency_ms={}",
                    goldenCase.query(), vectorRank, rerankedRank, latencyMs);
        }

        int n = Math.max(1, goldenSet.size());
        var report = new RerankEvaluationReport(ragConfigData.getRerankerModel(), topN, topK, goldenSet.size(),
                round(vectorMrr / n), round(rerankedMrr / n), round(vectorRecall / n), round(rerankedRecall / n),
                latencySum / n, failures, results);
        log.info("Rerank eval finished: model={} questions={} MRR@{} {} -> {} recall@{} {} -> {} avg_latency_ms={} failures={}",
                report.rerankerModel(), report.questions(), topK, report.vectorMrr(), report.rerankedMrr(),
                topK, report.vectorRecall(), report.rerankedRecall(), report.averageRerankLatencyMs(), failures);
        return report;
    }

    List<GoldenCase> loadGoldenSet() {
        return loadGoldenSet(GOLDEN_SET);
    }

    List<GoldenCase> loadGoldenSet(String file) {
        try (InputStream in = new ClassPathResource(file).getInputStream()) {
            return objectMapper.readValue(in, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
