package com.genai.first.retrievalpost.eval;

import java.util.List;

/**
 * Result of one reranker evaluation run over the golden set.
 *
 * @param vectorMrr     MRR@k of the vector-search order (no reranking)
 * @param rerankedMrr   MRR@k after reranking
 * @param vectorRecall  recall@k of the vector-search order
 * @param rerankedRecall recall@k after reranking
 */
public record RerankEvaluationReport(String rerankerModel,
                                     int topN,
                                     int topK,
                                     int questions,
                                     double vectorMrr,
                                     double rerankedMrr,
                                     double vectorRecall,
                                     double rerankedRecall,
                                     long averageRerankLatencyMs,
                                     int rerankerFailures,
                                     List<CaseResult> cases) {

    /** rank = 1-based position of the first chunk from the expected source in the top k, 0 = not found */
    public record CaseResult(String query, String relevantSource, int vectorRank, int rerankedRank,
                             long rerankLatencyMs, String error) {
    }
}
