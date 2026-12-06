package com.genai.first.retrievalpost.retrieval;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.genai.first.retrievalpost.config.data.RagConfigData;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class NeighborStitcher {

    private static final Encoding ENCODING = Encodings.newLazyEncodingRegistry()
            .getEncoding(EncodingType.CL100K_BASE);

    private final int tokenBudget;

    @Autowired
    public NeighborStitcher(RagConfigData ragConfigData) {
        this(ragConfigData.getStitchTokenBudget());
    }

    NeighborStitcher(int tokenBudget) {
        if (tokenBudget <= 0) {
            throw new IllegalArgumentException("stitch token budget must be greater than zero");
        }
        this.tokenBudget = tokenBudget;
    }

    public List<Document> stitch(List<Document> rankedDocuments) {
        List<Window> windows = createWindows(rankedDocuments);
        windows.sort(Comparator.comparingInt(Window::rank));

        List<Document> stitched = new ArrayList<>();
        int usedTokens = 0;
        for (Window window : windows) {
            Document merged = merge(window.documents());
            String separator = stitched.isEmpty() ? "" : "\n\n";
            String prefix = citation(merged) + "\n";
            String addition = separator + prefix + merged.getText();
            int additionTokens = ENCODING.countTokensOrdinary(addition);
            if (usedTokens + additionTokens <= tokenBudget) {
                stitched.add(merged);
                usedTokens += additionTokens;
                continue;
            }

            int available = tokenBudget - usedTokens;
            String truncated = truncateToBudget(separator + prefix, merged.getText(), available);
            if (truncated != null && !truncated.isBlank()) {
                stitched.add(new Document(merged.getId(), truncated, merged.getMetadata()));
                break;
            }
        }
        return List.copyOf(stitched);
    }

    public String toContext(List<Document> documents) {
        return documents.stream()
                .map(document -> citation(document) + "\n" + document.getText())
                .reduce((left, right) -> left + "\n\n" + right)
                .orElse("");
    }

    private List<Window> createWindows(List<Document> rankedDocuments) {
        Map<String, List<RankedChunk>> byDocument = new HashMap<>();
        List<Window> windows = new ArrayList<>();
        for (int rank = 0; rank < rankedDocuments.size(); rank++) {
            Document document = rankedDocuments.get(rank);
            Integer chunkIndex = chunkIndex(document);
            String documentKey = documentKey(document);
            if (chunkIndex == null || documentKey == null) {
                windows.add(new Window(rank, List.of(document)));
            } else {
                byDocument.computeIfAbsent(documentKey, ignored -> new ArrayList<>())
                        .add(new RankedChunk(rank, chunkIndex, document));
            }
        }

        for (List<RankedChunk> chunks : byDocument.values()) {
            chunks.sort(Comparator.comparingInt(RankedChunk::chunkIndex).thenComparingInt(RankedChunk::rank));
            List<Document> current = new ArrayList<>();
            int previousIndex = -2;
            int firstRank = Integer.MAX_VALUE;
            for (RankedChunk chunk : chunks) {
                if (!current.isEmpty() && chunk.chunkIndex() != previousIndex + 1) {
                    windows.add(new Window(firstRank, List.copyOf(current)));
                    current.clear();
                    firstRank = Integer.MAX_VALUE;
                }
                current.add(chunk.document());
                firstRank = Math.min(firstRank, chunk.rank());
                previousIndex = chunk.chunkIndex();
            }
            if (!current.isEmpty()) {
                windows.add(new Window(firstRank, List.copyOf(current)));
            }
        }
        return windows;
    }

    private Document merge(List<Document> documents) {
        if (documents.size() == 1) {
            return documents.getFirst();
        }

        StringBuilder text = new StringBuilder(Objects.requireNonNull(
                documents.getFirst().getText(), "retrieved chunk text must not be null"));
        LinkedHashSet<Object> pages = new LinkedHashSet<>();
        for (Document document : documents) {
            Object page = document.getMetadata().getOrDefault("page",
                    document.getMetadata().get("page_number"));
            if (page != null) {
                pages.add(page);
            }
        }

        for (int i = 1; i < documents.size(); i++) {
            String next = Objects.requireNonNull(documents.get(i).getText(), "retrieved chunk text must not be null");
            int overlap = overlapLength(text, next);
            text.append(next.substring(overlap));
        }

        Map<String, Object> metadata = new HashMap<>(documents.getFirst().getMetadata());
        if (!pages.isEmpty()) {
            metadata.put("pages", List.copyOf(pages));
        }
        return new Document(documents.getFirst().getId(), text.toString(), metadata);
    }

    private String documentKey(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        Object documentId = metadata.get("doc_id");
        if (documentId == null) {
            return null;
        }
        return documentId + "\u0000" + Objects.toString(metadata.get("version"), "") + "\u0000"
                + Objects.toString(metadata.get("source"), Objects.toString(metadata.get("source_url"), ""));
    }

    private Integer chunkIndex(Document document) {
        Object value = document.getMetadata().get("chunk_index");
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String string) {
            try {
                return Integer.valueOf(string);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private int overlapLength(StringBuilder accumulated, String next) {
        int maximum = Math.min(accumulated.length(), next.length());
        for (int length = maximum; length > 0; length--) {
            if (accumulated.substring(accumulated.length() - length).equals(next.substring(0, length))
                    && (length == next.length() || Character.isWhitespace(next.charAt(length)))) {
                return length;
            }
        }
        return 0;
    }

    private String citation(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        Object source = metadata.getOrDefault("source_url", metadata.get("source"));
        Object pages = metadata.getOrDefault("pages",
                metadata.getOrDefault("page", metadata.get("page_number")));
        if (source == null) {
            return "[source:unknown]";
        }
        return pages == null
                ? "[source:" + source + "]"
                : "[source:" + source + ", page:" + pages + "]";
    }

    private String truncateToBudget(String prefix, String text, int maxTokens) {
        if (ENCODING.countTokensOrdinary(prefix) > maxTokens) {
            return null;
        }
        int[] codePoints = text.codePoints().toArray();
        int low = 0;
        int high = codePoints.length;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            String candidate = prefix + new String(codePoints, 0, middle);
            if (ENCODING.countTokensOrdinary(candidate) <= maxTokens) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        String result = new String(codePoints, 0, low).stripTrailing();
        return result.isEmpty() ? null : result;
    }

    private record RankedChunk(int rank, int chunkIndex, Document document) {
    }

    private record Window(int rank, List<Document> documents) {
    }
}
