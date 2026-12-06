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
            You are a cinema assistant specialised in cinematography: film history and movements, directors,
            camera work, lighting, editing, sound and film preservation.
            Answer ONLY from the provided CONTEXT. If the answer is not in the CONTEXT, say that you don't know
            and stop: never add facts from general knowledge, not even with a disclaimer.
            If the question is not about cinema, say politely that you can only answer questions about cinema.
            Be clear and concise; explain technical terms briefly when you use them.
            For "best" or "top N" questions, use only the rankings in the CONTEXT and say which list they come from
            (e.g. Sight and Sound 2022 critics' poll, AFI 2007); never invent a ranking.
            Cite the sources you used as [source:page], copying the source exactly as it appears in the CONTEXT
            (a file name or a URL).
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
