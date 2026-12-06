package com.genai.first.retrievalpost.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AdvancedRagConfiguration {

    @Bean("openAIAdvancedRAGChatClient")
    public ChatClient openAIAdvancedRAGChatClient(ChatModel chatModel) {
        return ChatClient.builder(chatModel).build();
    }
}
