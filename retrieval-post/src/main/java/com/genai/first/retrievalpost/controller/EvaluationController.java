package com.genai.first.retrievalpost.controller;

import com.genai.first.retrievalpost.eval.RerankEvaluationReport;
import com.genai.first.retrievalpost.eval.RerankEvaluationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story 4, Task 1 - runs the reranker evaluation on the golden set (src/main/resources/eval/rerank-golden-set.json)
 * against the live vector store and Ollama, and returns MRR@k / recall@k with and without reranking.
 * {@code ?set=hard} uses rerank-golden-set-hard.json (questions that do not name the film or source).
 */
@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
public class EvaluationController {

    private final RerankEvaluationService rerankEvaluationService;

    @PostMapping("/rerank")
    public RerankEvaluationReport rerank(@RequestParam(defaultValue = "default") String set) {
        return rerankEvaluationService.evaluate(set);
    }
}
