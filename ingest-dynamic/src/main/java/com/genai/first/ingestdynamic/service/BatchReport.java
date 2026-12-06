package com.genai.first.ingestdynamic.service;

import java.util.List;

/**
 * Result of one ingestion run over all configured sources.
 */
public record BatchReport(String startedAt, List<DocumentResult> documents) {

    public long count(IngestionStatus status) {
        return documents.stream().filter(d -> d.status() == status).count();
    }

    public long getNewCount() {
        return count(IngestionStatus.NEW);
    }

    public long getNewVersionCount() {
        return count(IngestionStatus.NEW_VERSION);
    }

    public long getUnchangedCount() {
        return count(IngestionStatus.UNCHANGED);
    }

    public long getFailedCount() {
        return count(IngestionStatus.FAILED);
    }
}
