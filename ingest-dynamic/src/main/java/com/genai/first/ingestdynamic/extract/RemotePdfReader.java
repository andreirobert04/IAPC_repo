package com.genai.first.ingestdynamic.extract;

import com.genai.first.ingestdynamic.exception.IngestionException;
import com.genai.first.ingestdynamic.source.FetchedDocument;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a downloaded PDF page by page in content-stream order (same approach as ingest-static's
 * PdfTextPageReader, so multi-column pages and tables are not mixed up).
 */
public class RemotePdfReader {

    public record PdfContent(String title, List<FetchedDocument.Page> pages) {
    }

    public PdfContent read(byte[] bytes, String url) {
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(false);
            List<FetchedDocument.Page> pages = new ArrayList<>();
            for (int pageNumber = 1; pageNumber <= pdf.getNumberOfPages(); pageNumber++) {
                stripper.setStartPage(pageNumber);
                stripper.setEndPage(pageNumber);
                String text = stripper.getText(pdf);
                if (text != null && !text.isBlank()) {
                    pages.add(new FetchedDocument.Page(pageNumber, HtmlBoilerplateCleaner.normalize(text)));
                }
            }
            String title = pdf.getDocumentInformation() != null ? pdf.getDocumentInformation().getTitle() : null;
            return new PdfContent(title == null || title.isBlank() ? fileName(url) : title.strip(), pages);
        } catch (IOException e) {
            throw new IngestionException("Not a readable PDF: " + url, e);
        }
    }

    private static String fileName(String url) {
        String path = url.replaceAll("[?#].*$", "");
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
