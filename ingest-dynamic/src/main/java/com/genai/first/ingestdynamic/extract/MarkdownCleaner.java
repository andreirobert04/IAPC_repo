package com.genai.first.ingestdynamic.extract;

/**
 * Cleans markdown docs from a repository: keeps headings, paragraphs, lists and code,
 * removes front matter, HTML comments / tags, images, badges and link targets.
 */
public class MarkdownCleaner {

    public String clean(String markdown) {
        String text = markdown.replace("\r\n", "\n");
        text = text.replaceFirst("(?s)\\A---\\n.*?\\n---\\n", "");        // YAML front matter
        text = text.replaceAll("(?s)<!--.*?-->", "");                      // HTML comments
        text = text.replaceAll("\\[!\\[[^\\]]*]\\([^)]*\\)]\\([^)]*\\)", ""); // linked badges
        text = text.replaceAll("!\\[[^\\]]*]\\([^)]*\\)", "");             // images
        text = text.replaceAll("\\[([^\\]]+)]\\([^)]*\\)", "$1");          // [text](url) -> text
        text = text.replaceAll("(?m)^\\[[^\\]]+]:\\s*\\S+.*$", "");         // reference link definitions
        text = text.replaceAll("</?[a-zA-Z][^>]*>", "");                   // inline HTML tags
        return HtmlBoilerplateCleaner.normalize(text);
    }

    /** first "# heading" of the file, if any */
    public String title(String markdown, String fallback) {
        for (String line : markdown.split("\n")) {
            if (line.startsWith("# ")) {
                return line.substring(2).strip();
            }
        }
        return fallback;
    }
}
