package com.genai.first.ingestdynamic.store;

import org.springframework.ai.document.Document;

/** A chunk (text + metadata) together with its embedding vector. */
public record EmbeddedChunk(Document document, float[] embedding) {
}
