package com.genai.first.ingestdynamic.config;

import com.genai.first.ingestdynamic.chunking.OverlappingTextSplitter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

@Configuration
public class IngestDynamicConfiguration {

    @Bean
    public OverlappingTextSplitter overlappingTextSplitter(DynamicIngestionProperties properties) {
        var chunk = properties.getChunk();
        return new OverlappingTextSplitter(chunk.getSize(), chunk.getOverlap(), chunk.getMinChunkLength());
    }

    @Bean
    public HttpClient httpClient(DynamicIngestionProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(properties.getFetch().getTimeoutSeconds()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
