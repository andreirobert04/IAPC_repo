package com.genai.first.retrievalpre.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class QueryPreprocessorTest {

    private final QueryPreprocessor queryPreprocessor = new QueryPreprocessor();

    @Test
    void rulesAreOrderedAndPrecompiled() {
        var rules = queryPreprocessor.getRules();
        assertThat(rules).extracting(QueryPreprocessor.NormalizationRule::name).containsExactly(
                "collapse-whitespace",
                "strip-greeting-prefix",
                "strip-polite-prefix",
                "strip-polite-suffix",
                "strip-trailing-question-marks"
        );
        assertThat(rules).allSatisfy(rule -> assertThat(rule.pattern()).isNotNull());
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" -> \"{1}\"")
    @CsvSource(delimiter = '|', textBlock = """
              What is the incident policy?                                | What is the incident policy
            What is the backup policy???                                  | What is the backup policy
            Please explain the access control matrix?                     | explain the access control matrix
            Could you tell me the password rules?                         | the password rules
            Could you please list the update checklist steps??            | list the update checklist steps
            Can you explain secure development guidelines?                | explain secure development guidelines
            Can you please tell me who approves production access?        | who approves production access
            Would you please summarize the compliance responsibilities?   | summarize the compliance responsibilities
            Will you tell me the retention period?                        | the retention period
            Kindly clarify the incident escalation path?                  | clarify the incident escalation path
            I would like to know the MFA requirements.                    | the MFA requirements.
            I'd like to know how backups are verified?                    | how backups are verified
            I was wondering if you could tell me the SLA?                 | the SLA
            Hello, could you please tell me who is on call?               | who is on call
            Hi!   Can you   explain   the roles   ???                     | explain the roles
            Hey, please   let me know   the patch schedule?               | the patch schedule
            What are the steps in incident management, please?            | What are the steps in incident management
            How are secrets rotated? Thank you!                           | How are secrets rotated
            """)
    void stripsPolitePrefixesAndTrailingQuestionMarksAndIsIdempotent(String input, String expected) {
        String normalizedOnce = queryPreprocessor.prepare(input);
        String normalizedTwice = queryPreprocessor.prepare(normalizedOnce);

        assertThat(normalizedOnce).isEqualTo(expected);
        assertThat(normalizedTwice).isEqualTo(normalizedOnce);
    }

    @Test
    void nullOrBlankQueryBecomesEmpty() {
        assertThat(queryPreprocessor.prepare(null)).isEmpty();
        assertThat(queryPreprocessor.prepare("   \t\n  ")).isEmpty();
        assertThat(queryPreprocessor.prepare("Please???")).isEmpty();
    }

    @Test
    void doesNotStripMeaningfulWordsLikeHighOrCanOrCould() {
        assertThat(queryPreprocessor.prepare("High severity incident SLA?"))
                .isEqualTo("High severity incident SLA");
        assertThat(queryPreprocessor.prepare("Can admins delete audit logs?"))
                .isEqualTo("Can admins delete audit logs");
        assertThat(queryPreprocessor.prepare("Could encryption keys expire?"))
                .isEqualTo("Could encryption keys expire");
    }

    @Test
    void adversarialInputsFinishUnderTimeLimitWithoutReDoS() {
        List<String> adversarialInputs = List.of(
                "please ".repeat(50_000) + "what is the policy???",
                "hi, ".repeat(25_000) + "could you please ".repeat(10_000) + "explain",
                " ".repeat(100_000) + "what is the policy" + "?".repeat(100_000),
                "?".repeat(100_000) + "a" + "?".repeat(100_000),
                "a".repeat(100_000) + "   " + "b".repeat(100_000)
        );

        assertTimeoutPreemptively(Duration.ofMillis(500), () -> {
            for (String input : adversarialInputs) {
                String result = queryPreprocessor.prepare(input);
                assertThat(result).isNotNull();
            }
        });
    }

    @Test
    void preservesOriginalQueryInLogs() {
        Logger logger = (Logger) LoggerFactory.getLogger(QueryPreprocessor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            String rawQuery = "  Hi, could you please tell me what the incident policy is???  ";
            String prepared = queryPreprocessor.prepare(rawQuery);

            assertThat(prepared).isEqualTo("what the incident policy is");
            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .anySatisfy(msg -> assertThat(msg).contains("Original query: " + rawQuery))
                    .anySatisfy(msg -> assertThat(msg).contains("Normalized query: " + prepared));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
