package com.genai.first.retrievalpost.config.data;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Retrieval settings used by the QA side (the chunk/pdf settings live in ingestion-service).
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "app.rag")
public class RagConfigData {
    private int topK;
    private int retrievalTopN;
    private double similarityThreshold;
    private int stitchTokenBudget;
    private String rerankerModel;
    /**
     * Context window (tokens) for the reranker call. All top-N candidates are sent in one prompt
     * (20 x ~400 tokens), which does not fit Ollama's small default context: the prompt would be cut.
     */
    private int rerankerNumCtx = 16384;
}
