package com.genai.first.ingestdynamic.service;

public enum IngestionStatus {
    /** first version of the document */
    NEW,
    /** content changed: a new version was added, the previous one is kept with is_latest = false */
    NEW_VERSION,
    /** same checksum as the latest version: nothing written */
    UNCHANGED,
    /** the source could not be fetched / processed (logged, the batch continued) */
    FAILED
}
