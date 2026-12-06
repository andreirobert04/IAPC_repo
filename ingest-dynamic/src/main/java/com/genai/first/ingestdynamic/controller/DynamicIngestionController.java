package com.genai.first.ingestdynamic.controller;

import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;
import com.genai.first.ingestdynamic.service.BatchReport;
import com.genai.first.ingestdynamic.service.DynamicIngestionService;
import com.genai.first.ingestdynamic.store.VersionInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/ingest-dynamic")
@RequiredArgsConstructor
public class DynamicIngestionController {

    private final DynamicIngestionService ingestionService;
    private final DynamicIngestionProperties properties;

    /** re-runs the ingestion of all configured sources */
    @PostMapping("/run")
    public BatchReport runAll() {
        return ingestionService.ingestAll();
    }

    /** ingests the sources given in the body, e.g. [{"type":"web-page","url":"https://..."}] */
    @PostMapping("/ingest")
    public BatchReport ingest(@RequestBody List<DynamicIngestionProperties.Source> sources) {
        return ingestionService.ingest(sources);
    }

    @GetMapping("/sources")
    public List<DynamicIngestionProperties.Source> sources() {
        return properties.getSources();
    }

    /**
     * Versions stored for a source. key = the URL for web pages / PDFs, "github:owner/repo/path" for repository docs.
     */
    @GetMapping("/versions")
    public List<VersionInfo> versions(@RequestParam("key") String sourceKey) {
        return ingestionService.versions(sourceKey);
    }
}
