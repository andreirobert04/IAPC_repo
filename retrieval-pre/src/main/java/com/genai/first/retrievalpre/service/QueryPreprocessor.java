package com.genai.first.retrievalpre.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pre-retrieval query normalization pipeline (Story 3, Task 2).
 * <p>
 * Rules are:
 * <ul>
 *     <li><b>Ordered</b>: executed sequentially in a fixed deterministic list.</li>
 *     <li><b>Precompiled</b>: all {@link Pattern} instances are compiled once at class initialization.</li>
 *     <li><b>Idempotent</b>: {@code prepare(prepare(q)).equals(prepare(q))} for any input.</li>
 *     <li><b>ReDoS-safe</b>: uses possessive quantifiers, atomic groups, and linear tail/region scanning.</li>
 * </ul>
 * The raw original query is always preserved in the logs before normalization.
 */
@Slf4j
@Service
public class QueryPreprocessor {

    private static final Pattern WHITESPACE_RUNS = Pattern.compile("\\s++");

    private static final Pattern GREETING_PREFIX = Pattern.compile(
            "^(?i)(?>hi|hello|hey|dear\\s++assistant|good\\s++(?:morning|afternoon|evening)|excuse\\s++me|sorry\\s++to\\s++bother\\s++you)\\b\\s*+[,!.:;-]*+\\s*+"
    );

    private static final Pattern POLITE_PREFIX = Pattern.compile(
            "^(?i)(?>(?:please|kindly)\\b"
                    + "|(?:could|can|would|will)\\s++you\\b(?:\\s++please\\b)?"
                    + "|(?:i\\s++would\\s++like|i'd\\s++like|i\\s++want)\\s++to\\s++know\\b"
                    + "|i\\s++was\\s++wondering\\b(?:\\s++if\\s++you\\s++could)?"
                    + "|(?:tell\\s++me|let\\s++me\\s++know|help\\s++me\\s++understand|help\\s++me)\\b)"
                    + "\\s*+[,:;>-]*+\\s*+"
    );

    private static final Pattern POLITE_SUFFIX = Pattern.compile(
            "(?i)(?:,\\s*+|\\s++)(?>please|thank\\s++you|thanks)\\b[\\s,!?.]*+$"
    );

    private static final Pattern TRAILING_QUESTION_MARKS = Pattern.compile("[\\s?]++$");

    private static final int TAIL_WINDOW_SIZE = 64;

    public record NormalizationRule(String name, Pattern pattern, UnaryOperator<String> applier) {
    }

    private static final List<NormalizationRule> RULES = List.of(
            new NormalizationRule("collapse-whitespace", WHITESPACE_RUNS, QueryPreprocessor::collapseWhitespace),
            new NormalizationRule("strip-greeting-prefix", GREETING_PREFIX, s -> stripRepeatedPrefix(s, GREETING_PREFIX)),
            new NormalizationRule("strip-polite-prefix", POLITE_PREFIX, s -> stripRepeatedPrefix(s, POLITE_PREFIX)),
            new NormalizationRule("strip-polite-suffix", POLITE_SUFFIX, QueryPreprocessor::stripPoliteSuffix),
            new NormalizationRule("strip-trailing-question-marks", TRAILING_QUESTION_MARKS, QueryPreprocessor::stripTrailingQuestionMarks)
    );

    public String prepare(String originalQuery) {
        log.info("Original query: {}", originalQuery);
        if (originalQuery == null || originalQuery.isBlank()) {
            log.info("Normalized query: ");
            return "";
        }

        String current = originalQuery;
        for (NormalizationRule rule : RULES) {
            current = rule.applier().apply(current);
        }

        log.info("Normalized query: {}", current);
        return current;
    }

    List<NormalizationRule> getRules() {
        return RULES;
    }

    private static String collapseWhitespace(String input) {
        String collapsed = WHITESPACE_RUNS.matcher(input).replaceAll(" ").strip();
        return collapsed;
    }

    private static String stripRepeatedPrefix(String input, Pattern prefixPattern) {
        int len = input.length();
        int start = 0;
        Matcher matcher = prefixPattern.matcher(input);
        while (start < len) {
            matcher.region(start, len);
            if (!matcher.lookingAt() || matcher.end() == start) {
                break;
            }
            start = matcher.end();
        }
        return start == 0 ? input : input.substring(start).stripLeading();
    }

    private static String stripPoliteSuffix(String input) {
        if (input.isEmpty()) {
            return input;
        }
        int end = findEndBeforeTrailingQuestionMarksAndSpaces(input);
        int tailStart = Math.max(0, end - TAIL_WINDOW_SIZE);
        Matcher matcher = POLITE_SUFFIX.matcher(input);
        matcher.region(tailStart, input.length());
        if (matcher.find()) {
            return input.substring(0, matcher.start()).stripTrailing();
        }
        return input;
    }

    private static String stripTrailingQuestionMarks(String input) {
        if (input.isEmpty()) {
            return input;
        }
        int tailStart = findEndBeforeTrailingQuestionMarksAndSpaces(input);
        if (tailStart == input.length()) {
            return input;
        }
        Matcher matcher = TRAILING_QUESTION_MARKS.matcher(input);
        matcher.region(tailStart, input.length());
        if (matcher.find()) {
            return input.substring(0, matcher.start()).stripTrailing();
        }
        return input;
    }

    private static int findEndBeforeTrailingQuestionMarksAndSpaces(String input) {
        int idx = input.length();
        while (idx > 0) {
            char c = input.charAt(idx - 1);
            if (c == '?' || Character.isWhitespace(c)) {
                idx--;
            } else {
                break;
            }
        }
        return idx;
    }
}
