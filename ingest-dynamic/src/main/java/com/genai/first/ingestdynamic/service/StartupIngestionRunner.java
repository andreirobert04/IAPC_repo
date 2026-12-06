package com.genai.first.ingestdynamic.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Ingests the configured sources once at startup (app.dynamic.run-on-startup=true).
 * A failure never stops the service: it stays up and the run can be repeated with POST /api/ingest-dynamic/run.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.dynamic", name = "run-on-startup", havingValue = "true", matchIfMissing = true)
public class StartupIngestionRunner implements ApplicationRunner {

    private final DynamicIngestionService ingestionService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            ingestionService.ingestAll();
        } catch (Exception e) {
            log.error("Startup dynamic ingestion failed: {}", e.getMessage(), e);
        }
    }
}
