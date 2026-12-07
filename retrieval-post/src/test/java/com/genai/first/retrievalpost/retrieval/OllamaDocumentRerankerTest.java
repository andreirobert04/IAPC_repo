package com.genai.first.retrievalpost.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.genai.first.retrievalpost.config.data.RagConfigData;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OllamaDocumentRerankerTest {

    @Test
    void appliesPinnedModelAndUsesItsRanking() {
        var chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"ranking\":[2,1]}"));
        var config = new RagConfigData();
        config.setRerankerModel("qwen3:0.6b");
        var reranker = new OllamaDocumentReranker(chatModel, new ObjectMapper(), config);
        var candidates = List.of(
                new Document("1", "less relevant", Map.of()),
                new Document("2", "more relevant", Map.of()));

        var result = reranker.rerank("question", candidates);

        assertThat(result).containsExactly(candidates.get(1), candidates.get(0));
        var prompt = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        var options = prompt.getValue().getOptions();
        assertThat(options).isNotNull();
        assertThat(options.getModel()).isEqualTo("qwen3:0.6b");
    }

    @Test
    void rejectsMalformedRankingsSoThePipelineCanFallBack() {
        var chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"ranking\":[2,2]}"));
        var config = new RagConfigData();
        config.setRerankerModel("qwen3:0.6b");
        var reranker = new OllamaDocumentReranker(chatModel, new ObjectMapper(), config);

        assertThatThrownBy(() -> reranker.rerank("question",
                List.of(
                        new Document("1", "first", Map.of()),
                        new Document("2", "second", Map.of()))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void sendsALargeContextWindowSoTheFullCandidateListFits() {
        var chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"ranking\":[1,2]}"));
        var config = new RagConfigData();
        config.setRerankerModel("qwen3:0.6b");
        var reranker = new OllamaDocumentReranker(chatModel, new ObjectMapper(), config);

        reranker.rerank("question", List.of(
                new Document("1", "first", Map.of()),
                new Document("2", "second", Map.of())));

        var prompt = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        var options = (org.springframework.ai.ollama.api.OllamaOptions) prompt.getValue().getOptions();
        assertThat(options.getNumCtx()).isEqualTo(16384);
        assertThat(options.getNumPredict()).isGreaterThanOrEqualTo(64);
    }

    @Test
    void partialRankingPutsRankedCandidatesFirstAndKeepsTheRestInVectorOrder() {
        var chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"ranking\":[3]}"));
        var config = new RagConfigData();
        config.setRerankerModel("qwen3:0.6b");
        config.setTopK(1);
        var reranker = new OllamaDocumentReranker(chatModel, new ObjectMapper(), config);
        var candidates = List.of(
                new Document("1", "first", Map.of()),
                new Document("2", "second", Map.of()),
                new Document("3", "third", Map.of()));

        assertThat(reranker.rerank("question", candidates))
                .containsExactly(candidates.get(2), candidates.get(0), candidates.get(1));
    }

    @Test
    void emptyRankingIsRejectedSoThePipelineCanFallBack() {
        var chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"ranking\":[]}"));
        var config = new RagConfigData();
        config.setRerankerModel("qwen3:0.6b");
        var reranker = new OllamaDocumentReranker(chatModel, new ObjectMapper(), config);

        assertThatThrownBy(() -> reranker.rerank("question",
                List.of(new Document("1", "first", Map.of()), new Document("2", "second", Map.of()))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void understandsAnswersWithAThinkBlockOrTextAroundTheJson() {
        assertThat(OllamaDocumentReranker.jsonPart("<think>\nsome reasoning\n</think>\n{\"ranking\":[2,1]}"))
                .isEqualTo("{\"ranking\":[2,1]}");
        assertThat(OllamaDocumentReranker.jsonPart("Here it is: ```json {\"ranking\":[1]} ```"))
                .isEqualTo("{\"ranking\":[1]}");
    }

    private static ChatResponse response(String output) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(output))));
    }
}
