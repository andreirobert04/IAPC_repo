package com.genai.first.ingestdynamic.source;

import com.genai.first.ingestdynamic.config.SourceType;

import java.util.List;

/**
 * One document downloaded from the internet, already cleaned (no HTML / boilerplate).
 *
 * @param sourceKey stable identity of the document; doc_id is derived from it, so a new fetch of the same
 *                  source becomes a new version of the same document. For web pages and PDFs it is the URL,
 *                  for repository docs it is "github:owner/repo/path" (without the branch / commit).
 * @param sourceUrl the exact URL that was fetched (stored as source_url)
 * @param pages     cleaned text per page (web pages and markdown files have a single page)
 */
public record FetchedDocument(String sourceKey,
                              String sourceUrl,
                              SourceType type,
                              String title,
                              List<Page> pages) {

    public record Page(int number, String text) {
    }

    public String fullText() {
        return String.join("\n\n", pages.stream().map(Page::text).toList());
    }
}
