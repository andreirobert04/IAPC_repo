package com.genai.first.ingestdynamic.config;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Kinds of internet sources supported by Story 2, Task 1.
 * Written in kebab case in application.yaml and in JSON: web-page, remote-pdf, github-repo.
 */
public enum SourceType {
    WEB_PAGE,
    REMOTE_PDF,
    GITHUB_REPO;

    @JsonValue
    public String kebabName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    @JsonCreator
    public static SourceType from(String value) {
        return SourceType.valueOf(value.strip().toUpperCase(Locale.ROOT).replace('-', '_'));
    }
}
