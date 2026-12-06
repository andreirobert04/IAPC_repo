package com.genai.first.ingestdynamic.store;

import java.util.List;
import java.util.Optional;

/**
 * Story 2, Task 2 - storage of dynamic documents with versioning.
 * Unlike ingest-static (which replaces the old chunks), a new version is ADDED and the previous
 * chunks stay in the collection, marked is_latest = false with valid_to set.
 */
public interface VersionedChunkStore {

    /** the version currently marked is_latest = true, if the document was ingested before */
    Optional<VersionInfo> findLatest(String docId);

    /**
     * Stores the chunks of a new version (is_latest = true) and, in the same request, marks every
     * previous latest chunk of the document as is_latest = false with valid_to = validFrom.
     */
    void addVersion(String docId, List<EmbeddedChunk> chunks, String validFrom);

    /** all stored versions of a document, oldest first */
    List<VersionInfo> listVersions(String docId);
}
