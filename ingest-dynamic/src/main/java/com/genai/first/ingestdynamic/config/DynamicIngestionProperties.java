package com.genai.first.ingestdynamic.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * app.dynamic.* (see application.yaml and README).
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "app.dynamic")
public class DynamicIngestionProperties {

    /** ingest all configured sources when the service starts */
    private boolean runOnStartup = true;

    private Chunk chunk = new Chunk();
    private Fetch fetch = new Fetch();
    private List<Source> sources = new ArrayList<>();

    @Data
    public static class Chunk {
        private int size = 400;
        private int overlap = 50;
        private int minChunkLength = 20;
    }

    @Data
    public static class Fetch {
        private int timeoutSeconds = 20;
        /** responses larger than this are rejected */
        private long maxBytes = 10 * 1024 * 1024;
        private String userAgent = "IAPC-ingest-dynamic/1.0 (university RAG project; https://github.com/andreirobert04/IAPC_repo)";
        /** max files taken from one repository folder */
        private int maxRepoFiles = 5;
    }

    @Data
    public static class Source {
        /** web-page | remote-pdf | github-repo */
        private SourceType type;
        /** web-page / remote-pdf */
        private String url;
        /** github-repo: owner/repo, folder and branch (ref) */
        private String repo;
        private String path = "";
        private String ref = "main";
        /** optional topic stored as doc_type (e.g. history, technique, editing), usable as a filter in retrieval-pre */
        private String docType;
    }
}
