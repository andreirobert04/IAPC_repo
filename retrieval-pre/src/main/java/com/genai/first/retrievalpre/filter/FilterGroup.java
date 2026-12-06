package com.genai.first.retrievalpre.filter;

import java.util.List;

/**
 * Composite boolean group combining child filters with AND / OR.
 */
public record FilterGroup(
        LogicalOperator logic,
        List<MetadataFilter> children
) implements MetadataFilter {
}
