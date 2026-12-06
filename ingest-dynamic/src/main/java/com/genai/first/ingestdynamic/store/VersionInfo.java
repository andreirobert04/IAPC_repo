package com.genai.first.ingestdynamic.store;

/**
 * One stored version of a dynamic document (used by GET /api/ingest-dynamic/versions).
 */
public record VersionInfo(int version,
                          boolean latest,
                          String validFrom,
                          String validTo,
                          String fetchedAt,
                          String sourceUrl,
                          String checksum,
                          int chunks) {
}
