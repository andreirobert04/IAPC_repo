package com.genai.first.ingestdynamic.source;

import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;
import com.genai.first.ingestdynamic.config.SourceType;
import com.genai.first.ingestdynamic.exception.IngestionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpDownloaderTest {

    private final DynamicIngestionProperties properties = new DynamicIngestionProperties();
    private final HttpDownloader downloader = new HttpDownloader(HttpClient.newHttpClient(), properties);

    @Test
    void rejectsNonHttpUrls() {
        assertThatThrownBy(() -> downloader.get("file:///etc/passwd", "*/*"))
                .isInstanceOf(IngestionException.class)
                .hasMessageContaining("Only http(s)");
    }

    @Test
    void rejectsSourcesWithMissingFields() {
        var fetcher = new HttpDocumentFetcher(downloader, properties, new ObjectMapper());
        var source = new DynamicIngestionProperties.Source();
        source.setType(SourceType.WEB_PAGE);

        assertThatThrownBy(() -> fetcher.fetch(source))
                .isInstanceOf(IngestionException.class)
                .hasMessageContaining("Missing 'url'");
    }

    @Test
    void sourceTypeIsReadFromKebabCase() {
        assertThat(SourceType.from("remote-pdf")).isEqualTo(SourceType.REMOTE_PDF);
        assertThat(SourceType.GITHUB_REPO.kebabName()).isEqualTo("github-repo");
    }
}
