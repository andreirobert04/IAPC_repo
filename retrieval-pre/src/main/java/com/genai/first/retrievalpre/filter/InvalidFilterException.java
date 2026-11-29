package com.genai.first.retrievalpre.filter;

import java.util.List;

/**
 * Thrown when a client-supplied metadata filter uses an unknown field, disallowed operator,
 * invalid value type, or malformed syntax. Mapped to HTTP 400 in AskController.
 */
public class InvalidFilterException extends RuntimeException {

    private final List<String> validFields;
    private final List<String> validOperators;

    public InvalidFilterException(String message, List<String> validFields, List<String> validOperators) {
        super(message + ". Valid fields: " + validFields + ", valid operators: " + validOperators);
        this.validFields = List.copyOf(validFields);
        this.validOperators = List.copyOf(validOperators);
    }

    public List<String> getValidFields() {
        return validFields;
    }

    public List<String> getValidOperators() {
        return validOperators;
    }
}
