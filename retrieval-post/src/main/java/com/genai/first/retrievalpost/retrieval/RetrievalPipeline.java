package com.genai.first.retrievalpost.retrieval;

import com.genai.first.retrievalpost.config.data.RagConfigData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class RetrievalPipeline {

    private final VectorStore vectorStore;
    private final DocumentReranker reranker;
    private final NeighborStitcher neighborStitcher;
    private final RagConfigData ragConfigData;

    public RetrievalPipeline(VectorStore vectorStore, DocumentReranker reranker,
                             NeighborStitcher neighborStitcher, RagConfigData ragConfigData) {
        this.vectorStore = vectorStore;
        this.reranker = reranker;
        this.neighborStitcher = neighborStitcher;
        this.ragConfigData = ragConfigData;
    }

    public List<Document> retrieve(String query, Filter.Expression filter) {
        int topK = Math.max(1, ragConfigData.getTopK());
        int topN = Math.max(topK, ragConfigData.getRetrievalTopN());
        List<Document> original = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(topN)
                .similarityThreshold(ragConfigData.getSimilarityThreshold())
                .filterExpression(filter)
                .build());
        if (original == null || original.isEmpty()) {
            return List.of();
        }

        List<Document> ranked = original;
        long startNanos = System.nanoTime();
        try {
            ranked = reranker.rerank(query, original);
            validateRanking(original, ranked);
            log.info("Reranker model={} input={} latency_ms={}", ragConfigData.getRerankerModel(),
                    original.size(), (System.nanoTime() - startNanos) / 1_000_000);
        } catch (RuntimeException e) {
            log.warn("Reranker model={} failed after latency_ms={}; retaining vector-search order: {}",
                    ragConfigData.getRerankerModel(), (System.nanoTime() - startNanos) / 1_000_000, e.toString());
        }

        return neighborStitcher.stitch(ranked.stream().limit(topK).toList());
    }

    private void validateRanking(List<Document> original, List<Document> ranked) {
        if (ranked == null || ranked.size() != original.size()
                || !ranked.stream().map(Document::getId).collect(java.util.stream.Collectors.toSet())
                .equals(original.stream().map(Document::getId).collect(java.util.stream.Collectors.toSet()))) {
            throw new IllegalStateException("Reranker did not return the same candidate set");
        }
    }

    public String toContext(List<Document> documents) {
        return neighborStitcher.toContext(documents);
    }
}
