package com.genai.first.retrievalpre.controller;

import com.genai.first.retrievalpre.client.RetrievalPostClient;
import com.genai.first.retrievalpre.filter.InvalidFilterException;
import com.genai.first.retrievalpre.filter.MetadataFilter;
import com.genai.first.retrievalpre.filter.MetadataFilterParser;
import com.genai.first.retrievalpre.service.QueryPreprocessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public entry point for questions (through the gateway: POST /retrieval-pre/api/ask).
 * Flow: retrieval-pre (normalize query + parse/validate metadata filter) -> retrieval-post (retrieve + answer with citations).
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AskController {

    private final QueryPreprocessor queryPreprocessor;
    private final MetadataFilterParser metadataFilterParser;
    private final RetrievalPostClient retrievalPostClient;

    @PostMapping("/ask")
    public String ask(@RequestBody String message,
                      @RequestParam MultiValueMap<String, String> queryParams) {
        String query = queryPreprocessor.prepare(message);
        MetadataFilter filter = metadataFilterParser.parse(queryParams);
        log.info("Parsed metadata filter: {}", filter);
        return retrievalPostClient.ask(query, filter);
    }

    @ExceptionHandler(InvalidFilterException.class)
    public ResponseEntity<Map<String, Object>> invalidFilter(InvalidFilterException e) {
        log.warn("Rejected invalid metadata filter: {}", e.getMessage());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "Invalid metadata filter");
        body.put("message", e.getMessage());
        body.put("validFields", e.getValidFields());
        body.put("validOperators", e.getValidOperators());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<String> retrievalPostUnavailable(IllegalStateException e) {
        log.error("retrieval-post is not available: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body("retrieval-post is not available (not registered in Eureka yet?)");
    }
}
