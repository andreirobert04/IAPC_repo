package com.genai.first.retrievalpre.filter;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Serializes a validated {@link MetadataFilter} AST into a canonical Spring AI filter expression.
 * Only validated, whitelisted nodes and escaped literals are emitted; raw user strings never pass through.
 */
public final class MetadataFilterSerializer {

    private MetadataFilterSerializer() {
    }

    public static String toFilterExpression(MetadataFilter filter) {
        if (filter == null) {
            return null;
        }
        if (filter instanceof FilterCondition condition) {
            return serializeCondition(condition);
        }
        if (filter instanceof FilterGroup group) {
            return serializeGroup(group);
        }
        throw MetadataFieldRegistry.invalidFilter("Unsupported filter node type");
    }

    private static String serializeCondition(FilterCondition condition) {
        String field = condition.field();
        var fieldType = MetadataFieldRegistry.requireValidField(field);
        MetadataFieldRegistry.requireValidOperator(field, fieldType, condition.operator());
        Object validatedValue = MetadataFieldRegistry.validateAndConvertValue(
                field, fieldType, condition.operator(), condition.value());

        String formattedValue = formatValue(condition.operator(), validatedValue);
        return field + " " + condition.operator().symbol() + " " + formattedValue;
    }

    private static String serializeGroup(FilterGroup group) {
        if (group.logic() == null || group.children() == null || group.children().isEmpty()) {
            throw MetadataFieldRegistry.invalidFilter("Filter group must specify logic and non-empty children");
        }
        if (group.children().size() == 1) {
            return toFilterExpression(group.children().get(0));
        }
        String delimiter = " " + group.logic().name() + " ";
        return group.children().stream()
                .map(child -> child instanceof FilterGroup cg && cg.children().size() > 1
                        ? "(" + toFilterExpression(cg) + ")"
                        : toFilterExpression(child))
                .collect(Collectors.joining(delimiter));
    }

    private static String formatValue(FilterOperator operator, Object value) {
        if (operator.isMultiValue()) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) value;
            return "[" + list.stream().map(MetadataFilterSerializer::formatScalar).collect(Collectors.joining(", ")) + "]";
        }
        return formatScalar(value);
    }

    private static String formatScalar(Object value) {
        if (value instanceof Number) {
            return value.toString();
        }
        String escaped = value.toString()
                .replace("\\", "\\\\")
                .replace("'", "\\'");
        return "'" + escaped + "'";
    }
}
