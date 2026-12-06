package com.genai.first.ingestdynamic.source;

import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;
import com.genai.first.ingestdynamic.exception.IngestionException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * GET with a timeout and a size limit, so one slow or huge source cannot block the batch.
 */
@Component
@RequiredArgsConstructor
public class HttpDownloader {

    private final HttpClient httpClient;
    private final DynamicIngestionProperties properties;

    public byte[] get(String url, String accept) {
        var fetch = properties.getFetch();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IngestionException("Invalid URL: " + url, e);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IngestionException("Only http(s) URLs are supported: " + url);
        }
        var request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(fetch.getTimeoutSeconds()))
                .header("User-Agent", fetch.getUserAgent())
                .header("Accept", accept)
                .GET()
                .build();
        try {
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IngestionException("HTTP " + response.statusCode() + " for " + url);
                }
                return readLimited(body, fetch.getMaxBytes(), url);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestionException("Interrupted while fetching " + url, e);
        } catch (IOException e) {
            throw new IngestionException("Could not fetch " + url + ": " + e.getMessage(), e);
        }
    }

    private static byte[] readLimited(InputStream body, long maxBytes, String url) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = body.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IngestionException("Response larger than " + maxBytes + " bytes: " + url);
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
