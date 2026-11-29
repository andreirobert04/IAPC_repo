package com.genai.first.retrievalpre.filter;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Validated, structured metadata filter AST node (Story 3, Task 1).
 * Raw filter strings never reach the vector database; only validated instances of this tree are serialized.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = FilterCondition.class, name = "condition"),
        @JsonSubTypes.Type(value = FilterGroup.class, name = "group")
})
public sealed interface MetadataFilter permits FilterCondition, FilterGroup {
}
