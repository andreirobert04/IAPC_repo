package com.genai.first.retrievalpost.controller;

import com.genai.first.retrievalpost.filter.LatestVersionFilter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.QuestionAnswerAdvisor;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.function.Function;

@Slf4j
@RestController
@RequestMapping("/api/internal-qa")
public class InternalQAController {

    private final ChatClient chatClient;
    private final Function<Filter.Expression, QuestionAnswerAdvisor> advisorFactory;

    private static final String SYSTEM_PROMPT = """
            You are an internal-docs assistant.
            Provide clear and concise solutions, troubleshooting steps, and recommendations.
            Use ONLY the provided CONTEXT. If not found, say I don't know.
            Cite sources as [source:page_number].
            Each CONTEXT passage starts with a header like [source:filename.pdf, page_number:12].
            When citing, copy the header’s values exactly (do not simplify to [source:12] or change labels).
            """;

    public InternalQAController(@Qualifier("openAIAdvancedRAGChatClient") ChatClient chatClient,
                                Function<Filter.Expression, QuestionAnswerAdvisor> advisorFactory) {
        this.chatClient = chatClient;
        this.advisorFactory = advisorFactory;
    }

    @PostMapping("/ask")
    public String getInformationFromInternalDocs(@RequestBody String message,
                                                 @RequestParam(value = "filter", required = false) String filter) {
        // Only the latest version of each document is searched, unless the filter asks for a version (Story 2, Task 2)
        var effectiveFilter = LatestVersionFilter.apply(filter);

        var response = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(message)
                .advisors(advisorFactory.apply(effectiveFilter))
                .call()
                .chatResponse();

        Object retrieved = response.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        log.info("Retrieved {} chunk(s) for filter {}", retrieved instanceof List<?> docs ? docs.size() : 0, effectiveFilter);
        return response.getResult().getOutput().getText();
    }
}
