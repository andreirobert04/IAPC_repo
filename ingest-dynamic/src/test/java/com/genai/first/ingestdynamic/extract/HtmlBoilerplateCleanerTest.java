package com.genai.first.ingestdynamic.extract;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlBoilerplateCleanerTest {

    private final HtmlBoilerplateCleaner cleaner = new HtmlBoilerplateCleaner();

    private static final String PAGE = """
            <html><head><title>Password Storage Cheat Sheet</title><style>body{color:red}</style></head>
            <body>
              <header><a href="/">Home</a> <a href="/about">About</a></header>
              <nav class="main-nav"><ul><li>Index</li><li>Contact</li></ul></nav>
              <div id="cookie-banner">We use cookies. <button>Accept all</button></div>
              <div class="cc-window consent">Manage consent preferences</div>
              <main>
                <h1>Password Storage</h1>
                <p>Use Argon2id with a minimum configuration of 19 MiB of memory.</p>
                <ul><li>Never store plain-text passwords.</li><li>Use a unique salt.</li></ul>
                <table><tr><td>bcrypt</td><td>work factor 10</td></tr></table>
              </main>
              <aside class="sidebar">Related articles</aside>
              <footer>Copyright 2026 - Privacy policy</footer>
              <script>trackVisitor();</script>
            </body></html>
            """;

    @Test
    void keepsMainContentAndRemovesBoilerplate() {
        var page = cleaner.clean(PAGE, "https://example.org/password");

        assertThat(page.title()).isEqualTo("Password Storage Cheat Sheet");
        assertThat(page.text())
                .contains("Password Storage")
                .contains("Use Argon2id with a minimum configuration of 19 MiB of memory.")
                .contains("- Never store plain-text passwords.")
                .contains("bcrypt | work factor 10")
                .doesNotContain("Home")
                .doesNotContain("Index")
                .doesNotContain("cookies")
                .doesNotContain("consent")
                .doesNotContain("Related articles")
                .doesNotContain("Copyright")
                .doesNotContain("trackVisitor")
                .doesNotContain("color:red");
    }

    @Test
    void pageWithoutMainUsesBodyWithoutBoilerplate() {
        var page = cleaner.clean("""
                <html><body><nav>Menu</nav><div class="content"><p>Real text of the page.</p></div>
                <div class="gdpr-notice">Accept GDPR</div><footer>Footer</footer></body></html>
                """, "https://example.org");

        assertThat(page.text()).isEqualTo("Real text of the page.");
    }

    @Test
    void pageWithOnlyBoilerplateGivesEmptyText() {
        var page = cleaner.clean("<html><body><nav>Menu</nav><footer>Footer</footer></body></html>", "https://example.org");

        assertThat(page.text()).isBlank();
    }

    @Test
    void markdownCleanerRemovesBadgesImagesAndLinkTargets() {
        var markdown = """
                ---
                layout: page
                ---
                # Logging Cheat Sheet
                [![Build](https://img.shields.io/badge.svg)](https://ci.example.org)
                ![diagram](img/flow.png)
                <!-- internal note -->
                Log security events, see the [OWASP guide](https://owasp.org/guide).
                """;
        var cleaner = new MarkdownCleaner();

        assertThat(cleaner.title(markdown, "x.md")).isEqualTo("Logging Cheat Sheet");
        assertThat(cleaner.clean(markdown))
                .isEqualTo("# Logging Cheat Sheet\n\nLog security events, see the OWASP guide.");
    }
}
