package com.genai.first.retrievalpre.filter;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Whitelisted comparison operators for metadata filtering (Story 3, Task 1).
 */
public enum FilterOperator {
    EQ("==", "eq"),
    NE("!=", "ne"),
    GT(">", "gt"),
    GTE(">=", "gte"),
    LT("<", "lt"),
    LTE("<=", "lte"),
    IN("IN", "in"),
    NIN("NIN", "nin");

    private final String symbol;
    private final String alias;

    FilterOperator(String symbol, String alias) {
        this.symbol = symbol;
        this.alias = alias;
    }

    public String symbol() {
        return symbol;
    }

    public String alias() {
        return alias;
    }

    public boolean isMultiValue() {
        return this == IN || this == NIN;
    }

    public boolean isRangeOperator() {
        return this == GT || this == GTE || this == LT || this == LTE;
    }

    public static Optional<FilterOperator> fromToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String normalized = token.strip().toLowerCase(Locale.ROOT);
        for (FilterOperator op : values()) {
            if (op.symbol.toLowerCase(Locale.ROOT).equals(normalized) || op.alias.equals(normalized)) {
                return Optional.of(op);
            }
        }
        return Optional.empty();
    }

    public static List<String> validSymbols() {
        return Arrays.stream(values()).map(FilterOperator::symbol).toList();
    }
}
