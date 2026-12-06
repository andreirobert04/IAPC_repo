package com.genai.first.retrievalpost.retrieval;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.EncodingType;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NeighborStitcherTest {

    @Test
    void stitchesFromTheFirstChunkAndDeduplicatesOverlappingText() {
        var stitcher = new NeighborStitcher(200);
        var result = stitcher.stitch(List.of(
                chunk("1", 1, "shared phrase ends here"),
                chunk("0", 0, "The beginning has shared phrase")));

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getText()).isEqualTo("The beginning has shared phrase ends here");
    }

    @Test
    void stitchesThroughTheLastChunk() {
        var stitcher = new NeighborStitcher(200);
        var result = stitcher.stitch(List.of(
                chunk("2", 2, "last part"),
                chunk("1", 1, "middle part before last")));

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getText()).isEqualTo("middle part before last part");
    }

    @Test
    void leavesASingleChunkDocumentUnchanged() {
        var onlyChunk = chunk("0", 0, "A complete standalone passage.");

        var result = new NeighborStitcher(200).stitch(List.of(onlyChunk));

        assertThat(result).containsExactly(onlyChunk);
    }

    @Test
    void neverStitchesAcrossDocumentOrVersionBoundaries() {
        var first = chunk("a", 0, "first document");
        var second = new Document("b", "second document",
                Map.of("doc_id", "doc-b", "version", 1, "source", "b.pdf", "chunk_index", 1));
        var otherVersion = new Document("c", "different version",
                Map.of("doc_id", "doc-a", "version", 2, "source", "a.pdf", "chunk_index", 1));

        var result = new NeighborStitcher(200).stitch(List.of(first, second, otherVersion));

        assertThat(result).hasSize(3);
        assertThat(result).extracting(Document::getText)
                .containsExactly("first document", "second document", "different version");
    }

    @Test
    void enforcesTheContextTokenBudgetIncludingCitations() {
        var source = new Document("0", "policy ".repeat(100),
                Map.of("doc_id", "doc-a", "version", 1, "source", "a.pdf", "chunk_index", 0, "page", 4));
        var stitcher = new NeighborStitcher(24);

        var context = stitcher.toContext(stitcher.stitch(List.of(source)));

        assertThat(Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE)
                .countTokensOrdinary(context)).isLessThanOrEqualTo(24);
        assertThat(context).startsWith("[source:a.pdf, page:4]");
    }

    private Document chunk(String id, int index, String text) {
        return new Document(id, text, Map.of(
                "doc_id", "doc-a",
                "version", 1,
                "source", "a.pdf",
                "chunk_index", index));
    }
}
