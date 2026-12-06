package com.genai.first.ingestdynamic.service;

public record DocumentResult(String source,
                             String docId,
                             IngestionStatus status,
                             Integer version,
                             int chunks,
                             String error) {

    static DocumentResult failed(String source, String error) {
        return new DocumentResult(source, null, IngestionStatus.FAILED, null, 0, error);
    }
}
