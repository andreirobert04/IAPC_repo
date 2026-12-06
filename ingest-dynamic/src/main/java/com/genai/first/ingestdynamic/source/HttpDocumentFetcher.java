package com.genai.first.ingestdynamic.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.genai.first.ingestdynamic.config.DynamicIngestionProperties;
import com.genai.first.ingestdynamic.config.SourceType;
import com.genai.first.ingestdynamic.exception.IngestionException;
import com.genai.first.ingestdynamic.extract.HtmlBoilerplateCleaner;
import com.genai.first.ingestdynamic.extract.MarkdownCleaner;
import com.genai.first.ingestdynamic.extract.RemotePdfReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.StreamSupport;

/**
 * Story 2, Task 1 - fetches the three kinds of internet sources:
 * <ul>
 *     <li>web-page: HTML, boilerplate removed with {@link HtmlBoilerplateCleaner}</li>
 *     <li>remote-pdf: PDF downloaded and read page by page</li>
 *     <li>github-repo: markdown docs of a third-party repository (one file or a folder), via the GitHub contents API</li>
 * </ul>
 */
@Slf4j
@Component
public class HttpDocumentFetcher implements DocumentFetcher {

    private static final String GITHUB_API = "https://api.github.com/repos/";
    private static final List<String> DOC_EXTENSIONS = List.of(".md", ".markdown", ".txt", ".rst", ".adoc");

    private final HttpDownloader downloader;
    private final DynamicIngestionProperties properties;
    private final ObjectMapper objectMapper;
    private final HtmlBoilerplateCleaner htmlCleaner = new HtmlBoilerplateCleaner();
    private final MarkdownCleaner markdownCleaner = new MarkdownCleaner();
    private final RemotePdfReader pdfReader = new RemotePdfReader();

    public HttpDocumentFetcher(HttpDownloader downloader, DynamicIngestionProperties properties, ObjectMapper objectMapper) {
        this.downloader = downloader;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<FetchedDocument> fetch(DynamicIngestionProperties.Source source) {
        if (source.getType() == null) {
            throw new IngestionException("Source without type: " + describe(source));
        }
        return switch (source.getType()) {
            case WEB_PAGE -> List.of(fetchWebPage(required(source.getUrl(), "url", source)));
            case REMOTE_PDF -> List.of(fetchPdf(required(source.getUrl(), "url", source)));
            case GITHUB_REPO -> fetchRepositoryDocs(source);
        };
    }

    private FetchedDocument fetchWebPage(String url) {
        String html = new String(downloader.get(url, "text/html,application/xhtml+xml"), StandardCharsets.UTF_8);
        var page = htmlCleaner.clean(html, url);
        if (page.text().isBlank()) {
            throw new IngestionException("No readable text left after removing boilerplate: " + url);
        }
        return new FetchedDocument(url, url, SourceType.WEB_PAGE, page.title(),
                List.of(new FetchedDocument.Page(1, page.text())));
    }

    private FetchedDocument fetchPdf(String url) {
        var pdf = pdfReader.read(downloader.get(url, "application/pdf"), url);
        if (pdf.pages().isEmpty()) {
            throw new IngestionException("PDF has no extractable text (scanned?): " + url);
        }
        return new FetchedDocument(url, url, SourceType.REMOTE_PDF, pdf.title(), pdf.pages());
    }

    private List<FetchedDocument> fetchRepositoryDocs(DynamicIngestionProperties.Source source) {
        String repo = required(source.getRepo(), "repo", source);
        String path = source.getPath() == null ? "" : source.getPath().replaceAll("^/+|/+$", "");
        String ref = source.getRef() == null || source.getRef().isBlank() ? "main" : source.getRef();
        String apiUrl = GITHUB_API + repo + "/contents/" + path + "?ref=" + URLEncoder.encode(ref, StandardCharsets.UTF_8);

        JsonNode listing = readJson(downloader.get(apiUrl, "application/vnd.github+json"), apiUrl);
        List<JsonNode> files = new ArrayList<>();
        if (listing.isArray()) {
            StreamSupport.stream(listing.spliterator(), false)
                    .filter(node -> "file".equals(node.path("type").asText()))
                    .filter(node -> isDocFile(node.path("name").asText()))
                    .sorted(Comparator.comparing(node -> node.path("name").asText()))
                    .limit(properties.getFetch().getMaxRepoFiles())
                    .forEach(files::add);
        } else if ("file".equals(listing.path("type").asText())) {
            files.add(listing);
        }
        if (files.isEmpty()) {
            throw new IngestionException("No documentation files found in " + repo + "/" + path + " @ " + ref);
        }

        List<FetchedDocument> documents = new ArrayList<>();
        for (JsonNode file : files) {
            String filePath = file.path("path").asText();
            String rawUrl = file.path("download_url").asText();
            String htmlUrl = file.path("html_url").asText(rawUrl);
            String markdown = new String(downloader.get(rawUrl, "text/plain"), StandardCharsets.UTF_8);
            String text = markdownCleaner.clean(markdown);
            if (text.isBlank()) {
                log.warn("Skipping empty repository doc {}", htmlUrl);
                continue;
            }
            // identity without the ref: fetching another branch / commit of the same file is a new version
            String sourceKey = "github:" + repo + "/" + filePath;
            documents.add(new FetchedDocument(sourceKey, htmlUrl, SourceType.GITHUB_REPO,
                    markdownCleaner.title(markdown, file.path("name").asText()),
                    List.of(new FetchedDocument.Page(1, text))));
        }
        return documents;
    }

    private JsonNode readJson(byte[] body, String url) {
        try {
            return objectMapper.readTree(body);
        } catch (IOException e) {
            throw new IngestionException("Invalid JSON from " + url, e);
        }
    }

    private static boolean isDocFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return DOC_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    private static String required(String value, String field, DynamicIngestionProperties.Source source) {
        if (value == null || value.isBlank()) {
            throw new IngestionException("Missing '" + field + "' for source " + describe(source));
        }
        return value.strip();
    }

    public static String describe(DynamicIngestionProperties.Source source) {
        if (source.getType() == SourceType.GITHUB_REPO) {
            return "github-repo " + source.getRepo() + "/" + source.getPath() + "@" + source.getRef();
        }
        return (source.getType() == null ? "?" : source.getType().name().toLowerCase(Locale.ROOT).replace('_', '-'))
                + " " + source.getUrl();
    }
}
