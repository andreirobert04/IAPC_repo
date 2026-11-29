package com.genai.first.retrievalpre.filter;

/**
 * Leaf condition comparing a whitelisted metadata field against a typed value.
 */
public record FilterCondition(
        String field,
        FilterOperator operator,
        Object value
) implements MetadataFilter {
}
