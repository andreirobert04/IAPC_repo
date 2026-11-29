package com.genai.first.retrievalpre.filter;

import java.util.Locale;
import java.util.Optional;

/**
 * Whitelisted boolean combinators for multi-variable metadata filters (Story 3, Task 1).
 */
public enum LogicalOperator {
    AND,
    OR;

    public static Optional<LogicalOperator> fromToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return switch (token.strip().toUpperCase(Locale.ROOT)) {
            case "AND" -> Optional.of(AND);
            case "OR" -> Optional.of(OR);
            default -> Optional.empty();
        };
    }
}
