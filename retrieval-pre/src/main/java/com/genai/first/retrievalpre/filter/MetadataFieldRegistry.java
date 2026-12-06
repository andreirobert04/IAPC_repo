package com.genai.first.retrievalpre.filter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Whitelist of metadata fields indexed in Qdrant and the operators/value types allowed on each.
 * Matches the metadata schema populated by ingest-static (RagConstants) and ingest-dynamic (DynamicConstants).
 */
public final class MetadataFieldRegistry {

    public enum FieldType {
        STRING,
        INTEGER
    }

    private static final Set<FilterOperator> STRING_OPERATORS = Set.of(
            FilterOperator.EQ,
            FilterOperator.NE,
            FilterOperator.IN,
            FilterOperator.NIN
    );

    private static final Set<FilterOperator> INTEGER_OPERATORS = Set.of(
            FilterOperator.EQ,
            FilterOperator.NE,
            FilterOperator.GT,
            FilterOperator.GTE,
            FilterOperator.LT,
            FilterOperator.LTE,
            FilterOperator.IN,
            FilterOperator.NIN
    );

    private static final Map<String, FieldType> ALLOWED_FIELDS;

    static {
        Map<String, FieldType> fields = new LinkedHashMap<>();
        fields.put("checksum", FieldType.STRING);
        fields.put("chunk_index", FieldType.INTEGER);
        fields.put("doc_id", FieldType.STRING);
        fields.put("doc_type", FieldType.STRING);
        fields.put("embedding_model", FieldType.STRING);
        fields.put("page", FieldType.INTEGER);
        fields.put("page_number", FieldType.INTEGER);
        fields.put("source", FieldType.STRING);
        fields.put("version", FieldType.INTEGER);
        // Story 2 - chunks from ingest-dynamic (internet sources)
        fields.put("source_type", FieldType.STRING);
        fields.put("source_url", FieldType.STRING);
        fields.put("title", FieldType.STRING);
        ALLOWED_FIELDS = Map.copyOf(fields);
    }

    private static final List<String> VALID_FIELDS_LIST = ALLOWED_FIELDS.keySet().stream().sorted().toList();
    private static final List<String> VALID_OPERATORS_LIST = buildValidOperatorsList();

    private MetadataFieldRegistry() {
    }

    private static List<String> buildValidOperatorsList() {
        List<String> ops = new ArrayList<>(FilterOperator.validSymbols());
        ops.add(LogicalOperator.AND.name());
        ops.add(LogicalOperator.OR.name());
        return List.copyOf(ops);
    }

    public static List<String> validFieldNames() {
        return VALID_FIELDS_LIST;
    }

    public static List<String> validOperatorSymbols() {
        return VALID_OPERATORS_LIST;
    }

    public static InvalidFilterException invalidFilter(String reason) {
        return new InvalidFilterException(reason, VALID_FIELDS_LIST, VALID_OPERATORS_LIST);
    }

    public static FieldType requireValidField(String field) {
        if (field == null || field.isBlank() || !ALLOWED_FIELDS.containsKey(field)) {
            throw invalidFilter("Invalid or non-whitelisted metadata field '" + field + "'");
        }
        return ALLOWED_FIELDS.get(field);
    }

    public static void requireValidOperator(String field, FieldType type, FilterOperator operator) {
        if (operator == null) {
            throw invalidFilter("Filter operator must not be null");
        }
        Set<FilterOperator> allowed = type == FieldType.INTEGER ? INTEGER_OPERATORS : STRING_OPERATORS;
        if (!allowed.contains(operator)) {
            throw invalidFilter("Operator '" + operator.symbol() + "' is not allowed for "
                    + type.name().toLowerCase() + " field '" + field + "'");
        }
    }

    public static Object validateAndConvertValue(String field, FieldType type, FilterOperator operator, Object rawValue) {
        if (operator.isMultiValue()) {
            if (!(rawValue instanceof List<?> list) || list.isEmpty()) {
                throw invalidFilter("Operator '" + operator.symbol() + "' on field '" + field
                        + "' requires a non-empty list of values");
            }
            List<Object> converted = new ArrayList<>(list.size());
            for (Object item : list) {
                converted.add(convertSingleValue(field, type, item));
            }
            return List.copyOf(converted);
        }
        if (rawValue instanceof List<?>) {
            throw invalidFilter("Operator '" + operator.symbol() + "' on field '" + field
                    + "' expects a single value, not a list");
        }
        return convertSingleValue(field, type, rawValue);
    }

    private static Object convertSingleValue(String field, FieldType type, Object rawValue) {
        if (rawValue == null) {
            throw invalidFilter("Value for field '" + field + "' must not be null");
        }
        if (type == FieldType.INTEGER) {
            if (rawValue instanceof Integer i) {
                return i.longValue();
            }
            if (rawValue instanceof Long l) {
                return l;
            }
            String str = rawValue.toString().strip();
            try {
                return Long.parseLong(str);
            } catch (NumberFormatException e) {
                throw invalidFilter("Field '" + field + "' expects an integer value, got '" + rawValue + "'");
            }
        }
        String str = rawValue.toString();
        if (str.isBlank()) {
            throw invalidFilter("String field '" + field + "' must not have a blank value");
        }
        return str;
    }
}
