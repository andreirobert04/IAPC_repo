package com.genai.first.ingestdynamic.config;

/**
 * Metadata schema of a dynamic chunk. The static fields (doc_id, version, source, page, chunk_index,
 * checksum, embedding_model) have the same names as in ingest-static, so retrieval works the same way.
 */
public final class DynamicConstants {

    private DynamicConstants() {
    }

    public static final String DOC_ID = "doc_id";
    public static final String VERSION = "version";
    public static final String SOURCE = "source";
    /** topic of the source (e.g. history, technique, editing); same key as in ingest-static */
    public static final String DOC_TYPE = "doc_type";
    public static final String PAGE = "page";
    public static final String CHUNK_INDEX = "chunk_index";
    public static final String CHECKSUM = "checksum";
    public static final String EMBEDDING_MODEL = "embedding_model";

    // Story 2, Task 1
    public static final String SOURCE_URL = "source_url";
    public static final String SOURCE_TYPE = "source_type";
    public static final String TITLE = "title";
    public static final String FETCHED_AT = "fetched_at";

    // Story 2, Task 2
    /**
     * Stored as the strings "true" / "false" (not as a JSON boolean): Spring AI's Qdrant filter converter
     * (1.0.0-M6) only translates string and number values, so a boolean could not be filtered from retrieval-post.
     */
    public static final String IS_LATEST = "is_latest";
    public static final String LATEST = "true";
    public static final String NOT_LATEST = "false";
    public static final String VALID_FROM = "valid_from";
    public static final String VALID_TO = "valid_to";

    /** Marks chunks written by this service, so ingest-static's clean-up never deletes them. */
    public static final String INGEST_ORIGIN = "ingest_origin";
    public static final String DYNAMIC_ORIGIN = "dynamic";

    public static final int INITIAL_VERSION = 1;
}
