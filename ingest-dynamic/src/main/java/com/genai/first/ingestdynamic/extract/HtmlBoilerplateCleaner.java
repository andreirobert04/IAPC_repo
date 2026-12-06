package com.genai.first.ingestdynamic.extract;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Story 2, Task 1 - removes the boilerplate of a web page (navigation, header, footer, sidebars,
 * cookie / consent banners, scripts, forms) and keeps the readable text of the main content,
 * one block (heading, paragraph, list item, table row) per line.
 */
public class HtmlBoilerplateCleaner {

    public record CleanPage(String title, String text) {
    }

    /** elements that are never content */
    private static final String BOILERPLATE_TAGS = "script, style, noscript, template, iframe, svg, canvas, "
            + "nav, header, footer, aside, form, button, input, select, textarea, dialog";

    /** ARIA roles used for the same parts of a page */
    private static final String BOILERPLATE_ROLES = "[role=navigation], [role=banner], [role=contentinfo], "
            + "[role=complementary], [role=search], [role=dialog], [role=alertdialog], [aria-hidden=true], [hidden]";

    /** id / class names of cookie banners, menus, share bars, ads ... (matched per word, case-insensitive) */
    private static final Pattern BOILERPLATE_NAME = Pattern.compile(
            "(^|[\\s_-])(cookie|cookies|consent|gdpr|cmp|onetrust|cookiebot|banner|navbar|nav|menu|breadcrumbs?|"
                    + "sidebar|footer|header|masthead|newsletter|subscribe|social|share|sharing|advert|ads|promo|"
                    + "popup|modal|skip-link|toc)([\\s_-]|$)",
            Pattern.CASE_INSENSITIVE);

    private static final Set<String> BLOCK_TAGS = Set.of(
            "p", "div", "section", "article", "main", "h1", "h2", "h3", "h4", "h5", "h6", "li", "ul", "ol",
            "pre", "blockquote", "table", "tr", "dt", "dd", "dl", "figcaption", "br", "hr");

    public CleanPage clean(String html, String baseUrl) {
        Document page = Jsoup.parse(html, baseUrl == null ? "" : baseUrl);
        String title = page.title();

        page.select(BOILERPLATE_TAGS).remove();
        page.select(BOILERPLATE_ROLES).remove();
        for (Element element : page.body().select("[id], [class]")) {
            if (element.parent() == null || element == page.body()) {
                continue; // already removed together with its parent
            }
            String names = element.id() + " " + element.className();
            if (BOILERPLATE_NAME.matcher(names).find() && !isMainContent(element)) {
                element.remove();
            }
        }

        Element content = mainContent(page);
        String text = toText(content);
        if (title == null || title.isBlank()) {
            Element h1 = content.selectFirst("h1");
            title = h1 != null ? h1.text() : "";
        }
        return new CleanPage(title.strip(), text);
    }

    /** main / article / [role=main] when the page has one, otherwise the whole body */
    private static Element mainContent(Document page) {
        Element main = page.selectFirst("main, [role=main], article");
        return main != null && !main.text().isBlank() ? main : page.body();
    }

    private static boolean isMainContent(Element element) {
        return element.is("main, article, [role=main]") || !element.select("main, article, [role=main]").isEmpty();
    }

    private static String toText(Element root) {
        var out = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode textNode) {
                    String value = node.parent() instanceof Element parent && parent.normalName().equals("pre")
                            ? textNode.getWholeText()
                            : textNode.text();
                    out.append(value);
                } else if (node instanceof Element element && BLOCK_TAGS.contains(element.normalName())) {
                    out.append('\n');
                    if (element.normalName().equals("li")) {
                        out.append("- ");
                    }
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (node instanceof Element element) {
                    if (BLOCK_TAGS.contains(element.normalName())) {
                        out.append('\n');
                    } else if (element.normalName().equals("td") || element.normalName().equals("th")) {
                        out.append(" | ");
                    }
                }
            }
        }, root);
        return normalize(out.toString());
    }

    static String normalize(String text) {
        return text.replace(' ', ' ')
                .replaceAll("[ \\t]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
    }
}
