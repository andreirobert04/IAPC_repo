package com.genai.first.retrievalpost.filter;

import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionTextParser;

/**
 * Story 2, Task 2 - by default the retriever only sees the LATEST version of each document.
 * <ul>
 *     <li>no filter: {@code is_latest != 'false'}</li>
 *     <li>a filter without "version": {@code filter AND is_latest != 'false'}</li>
 *     <li>a filter that names a version (e.g. {@code version == 1}): used as it is, so an older version can be queried</li>
 * </ul>
 * "!= 'false'" (and not "== 'true'") keeps the static chunks from ingest-static, which have no is_latest field.
 * <p>
 * Two limitations of Spring AI's Qdrant filter converter (1.0.0-M6) are handled here:
 * <ul>
 *     <li>it only supports string and number values, so is_latest is stored as the string "true" / "false";</li>
 *     <li>it silently ignores a parenthesised group (it becomes an empty filter that matches everything), so the
 *     filter is built as an expression tree and the groups are removed (the tree already keeps the precedence).</li>
 * </ul>
 */
public final class LatestVersionFilter {

    public static final String IS_LATEST = "is_latest";
    public static final String VERSION = "version";

    private LatestVersionFilter() {
    }

    public static Filter.Expression latestOnly() {
        return new Filter.Expression(Filter.ExpressionType.NE, new Filter.Key(IS_LATEST), new Filter.Value("false"));
    }

    public static Filter.Expression apply(String filter) {
        if (filter == null || filter.isBlank()) {
            return latestOnly();
        }
        Filter.Expression userFilter = withoutGroups(new FilterExpressionTextParser().parse(filter));
        if (references(userFilter, VERSION)) {
            return userFilter;
        }
        return new Filter.Expression(Filter.ExpressionType.AND, userFilter, latestOnly());
    }

    /** true if the expression has a condition on the given metadata key */
    static boolean references(Filter.Operand operand, String key) {
        if (operand instanceof Filter.Key k) {
            return key.equals(k.key());
        }
        if (operand instanceof Filter.Group group) {
            return references(group.content(), key);
        }
        if (operand instanceof Filter.Expression expression) {
            return references(expression.left(), key)
                    || (expression.right() != null && references(expression.right(), key));
        }
        return false;
    }

    /** removes the Group nodes (except under NOT, which the Qdrant converter expects as NOT(Group)) */
    static Filter.Expression withoutGroups(Filter.Expression expression) {
        return (Filter.Expression) strip(expression);
    }

    private static Filter.Operand strip(Filter.Operand operand) {
        if (operand instanceof Filter.Group group) {
            return strip(group.content());
        }
        if (operand instanceof Filter.Expression expression) {
            if (expression.type() == Filter.ExpressionType.NOT) {
                var inner = (Filter.Expression) strip(expression.left());
                return new Filter.Expression(Filter.ExpressionType.NOT, new Filter.Group(inner));
            }
            return new Filter.Expression(expression.type(), strip(expression.left()),
                    expression.right() == null ? null : strip(expression.right()));
        }
        return operand;
    }
}
