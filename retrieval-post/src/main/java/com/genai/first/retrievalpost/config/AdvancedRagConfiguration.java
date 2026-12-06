package com.genai.first.retrievalpost.config;

import com.genai.first.retrievalpost.config.data.RagConfigData;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Function;

@Configuration
public class AdvancedRagConfiguration {

    @Bean("openAIAdvancedRAGChatClient")
    public ChatClient openAIAdvancedRAGChatClient(ChatModel chatModel) {
        // the retrieval advisor is added per request (it carries the metadata filter of that request)
        return ChatClient.builder(chatModel).build();
    }

    /**
     * Builds the QuestionAnswerAdvisor for one request. The filter is passed as an expression object
     * (not as text) so that LatestVersionFilter can remove the parenthesised groups that Spring AI's
     * Qdrant converter would otherwise ignore.
     */
    @Bean
    public Function<Filter.Expression, QuestionAnswerAdvisor> questionAnswerAdvisorFactory(VectorStore vectorStore,
                                                                                         RagConfigData ragConfigData) {
        return filter -> new QuestionAnswerAdvisor(vectorStore, SearchRequest.builder()
                .topK(ragConfigData.getTopK() > 0 ? ragConfigData.getTopK() : 4)
                .similarityThreshold(ragConfigData.getSimilarityThreshold())
                .filterExpression(filter)
                .build());
    }
}
