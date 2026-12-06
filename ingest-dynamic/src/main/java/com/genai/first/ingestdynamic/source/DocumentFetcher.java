package com.genai.first.ingestdynamic.source;

import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;

import java.util.List;

/**
 * Downloads and cleans one configured source. A repository source can produce several documents
 * (one per markdown file). Throws an exception when the source cannot be fetched.
 */
public interface DocumentFetcher {

    List<FetchedDocument> fetch(DynamicIngestionProperties.Source source);
}
