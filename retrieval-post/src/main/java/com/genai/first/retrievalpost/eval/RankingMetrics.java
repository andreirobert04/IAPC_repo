package com.genai.first.retrievalpost.eval;

import org.springframework.ai.document.Document;

import java.util.Collection;
import java.util.List;

/**
 * Ranking metrics used by the reranker evaluation (Story 4, Task 1).
 * A retrieved chunk is relevant when its "source" metadata equals the expected source of the question.
 */
public final class RankingMetrics {

    private RankingMetrics() {
    }

    /** 1-based rank of the first relevant chunk in the first {@code k} results, or 0 if there is none */
    public static int firstRelevantRank(List<Document> ranked, String relevantSource, int k) {
        return firstRelevantRank(ranked, List.of(relevantSource), k);
    }

    /** same, when several sources answer the question */
    public static int firstRelevantRank(List<Document> ranked, Collection<String> relevantSources, int k) {
        for (int i = 0; i < Math.min(k, ranked.size()); i++) {
            if (relevantSources.contains(ranked.get(i).getMetadata().get("source"))) {
                return i + 1;
            }
        }
        return 0;
    }

    /** reciprocal rank within the top k (MRR@k for one question) */
    public static double reciprocalRank(int rank) {
        return rank == 0 ? 0.0 : 1.0 / rank;
    }

    /** recall@k for one question with a single relevant source: 1 if it is in the top k */
    public static double recall(int rank) {
        return rank == 0 ? 0.0 : 1.0;
    }
}
