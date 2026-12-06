package com.genai.first.retrievalpost.retrieval;

import org.springframework.ai.document.Document;

import java.util.List;

@FunctionalInterface
public interface DocumentReranker {

    List<Document> rerank(String query, List<Document> candidates);
}
