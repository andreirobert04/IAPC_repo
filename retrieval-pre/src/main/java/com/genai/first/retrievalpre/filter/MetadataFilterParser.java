package com.genai.first.retrievalpre.filter;

import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Parses URL query parameters into a validated {@link MetadataFilter} AST object (Story 3, Task 1).
 * Supports both:
 * <ul>
 *     <li>Individual whitelisted URL parameters (e.g. {@code ?source=access_control_matrix.pdf&page=gte:1&logic=AND})</li>
 *     <li>A structured {@code filter} parameter (e.g. {@code ?filter=source == 'access_control_matrix.pdf' AND page >= 1})</li>
 * </ul>
 * Rejects any non-whitelisted field, disallowed operator, type mismatch, or syntax error with {@link InvalidFilterException}.
 */
@Component
public class MetadataFilterParser {

    static final String FILTER_PARAM = "filter";
    static final String LOGIC_PARAM = "logic";
    static final int MAX_EXPRESSION_LENGTH = 2048;
    static final int MAX_AST_DEPTH = 16;

    private static final Set<String> OPERATOR_PREFIXES = Set.of(
            "eq", "ne", "gt", "gte", "lt", "lte", "in", "nin"
    );

    /**
     * Parses query parameters into a validated {@link MetadataFilter}.
     *
     * @return {@code null} when no filter parameters are provided (standard unfiltered flow)
     */
    public MetadataFilter parse(MultiValueMap<String, String> queryParams) {
        if (queryParams == null || queryParams.isEmpty()) {
            return null;
        }

        LogicalOperator topLevelLogic = parseTopLevelLogic(queryParams.get(LOGIC_PARAM));
        List<MetadataFilter> nodes = new ArrayList<>();

        List<String> filterExpressions = queryParams.get(FILTER_PARAM);
        if (filterExpressions != null) {
            for (String expr : filterExpressions) {
                if (expr != null && !expr.isBlank()) {
                    nodes.add(parseExpression(expr));
                }
            }
        }

        for (Map.Entry<String, List<String>> entry : queryParams.entrySet()) {
            String paramName = entry.getKey();
            if (FILTER_PARAM.equals(paramName) || LOGIC_PARAM.equals(paramName)) {
                continue;
            }
            var fieldType = MetadataFieldRegistry.requireValidField(paramName);
            List<String> values = entry.getValue();
            if (values == null || values.isEmpty()) {
                throw MetadataFieldRegistry.invalidFilter("Missing value for field '" + paramName + "'");
            }
            for (String rawValue : values) {
                nodes.add(parseParamCondition(paramName, fieldType, rawValue));
            }
        }

        if (nodes.isEmpty()) {
            return null;
        }
        if (nodes.size() == 1) {
            return nodes.get(0);
        }
        return new FilterGroup(topLevelLogic, List.copyOf(nodes));
    }

    /**
     * Parses a structured filter expression string into a validated {@link MetadataFilter} AST.
     *
     * @return {@code null} when {@code expression} is {@code null} or blank
     */
    public MetadataFilter parseExpression(String expression) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        if (expression.length() > MAX_EXPRESSION_LENGTH) {
            throw MetadataFieldRegistry.invalidFilter(
                    "Filter expression exceeds maximum length of " + MAX_EXPRESSION_LENGTH + " characters");
        }
        List<Token> tokens = tokenize(expression);
        if (tokens.isEmpty()) {
            return null;
        }
        Parser parser = new Parser(tokens);
        MetadataFilter result = parser.parseOr(0);
        if (parser.hasNext()) {
            throw MetadataFieldRegistry.invalidFilter(
                    "Unexpected token '" + parser.peek().value() + "' in filter expression");
        }
        return result;
    }

    private LogicalOperator parseTopLevelLogic(List<String> logicValues) {
        if (logicValues == null || logicValues.isEmpty()) {
            return LogicalOperator.AND;
        }
        if (logicValues.size() > 1) {
            throw MetadataFieldRegistry.invalidFilter("Only one 'logic' parameter is allowed");
        }
        String raw = logicValues.get(0);
        if (raw == null || raw.isBlank()) {
            return LogicalOperator.AND;
        }
        return LogicalOperator.fromToken(raw)
                .orElseThrow(() -> MetadataFieldRegistry.invalidFilter(
                        "Invalid 'logic' value '" + raw + "'. Allowed values: AND, OR"));
    }

    private FilterCondition parseParamCondition(String field,
                                                MetadataFieldRegistry.FieldType fieldType,
                                                String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw MetadataFieldRegistry.invalidFilter("Value for field '" + field + "' must not be blank");
        }

        FilterOperator operator = FilterOperator.EQ;
        String valuePart = rawValue;

        int colonIdx = rawValue.indexOf(':');
        if (colonIdx > 0) {
            String candidatePrefix = rawValue.substring(0, colonIdx).toLowerCase(Locale.ROOT);
            if (OPERATOR_PREFIXES.contains(candidatePrefix)) {
                operator = FilterOperator.fromToken(candidatePrefix).orElseThrow();
                valuePart = rawValue.substring(colonIdx + 1);
            }
        }

        MetadataFieldRegistry.requireValidOperator(field, fieldType, operator);

        Object parsedValue;
        if (operator.isMultiValue()) {
            List<String> items = new ArrayList<>();
            for (String part : valuePart.split(",", -1)) {
                String trimmed = part.strip();
                if (!trimmed.isEmpty()) {
                    items.add(trimmed);
                }
            }
            parsedValue = MetadataFieldRegistry.validateAndConvertValue(field, fieldType, operator, items);
        } else {
            parsedValue = MetadataFieldRegistry.validateAndConvertValue(field, fieldType, operator, valuePart.strip());
        }

        return new FilterCondition(field, operator, parsedValue);
    }

    // ---- Tokenizer & Recursive-Descent Parser ----

    private enum TokenType {
        IDENT,
        STRING,
        NUMBER,
        OP,
        LPAREN,
        RPAREN,
        LBRACKET,
        RBRACKET,
        COMMA
    }

    private record Token(TokenType type, String value) {
    }

    private List<Token> tokenize(String input) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int len = input.length();

        while (i < len) {
            char c = input.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '(') {
                tokens.add(new Token(TokenType.LPAREN, "("));
                i++;
                continue;
            }
            if (c == ')') {
                tokens.add(new Token(TokenType.RPAREN, ")"));
                i++;
                continue;
            }
            if (c == '[') {
                tokens.add(new Token(TokenType.LBRACKET, "["));
                i++;
                continue;
            }
            if (c == ']') {
                tokens.add(new Token(TokenType.RBRACKET, "]"));
                i++;
                continue;
            }
            if (c == ',') {
                tokens.add(new Token(TokenType.COMMA, ","));
                i++;
                continue;
            }
            if (c == '\'' || c == '"') {
                char quote = c;
                StringBuilder sb = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < len) {
                    char ch = input.charAt(i);
                    if (ch == '\\' && i + 1 < len) {
                        sb.append(input.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    if (ch == quote) {
                        closed = true;
                        i++;
                        break;
                    }
                    sb.append(ch);
                    i++;
                }
                if (!closed) {
                    throw MetadataFieldRegistry.invalidFilter("Unterminated string literal in filter expression");
                }
                tokens.add(new Token(TokenType.STRING, sb.toString()));
                continue;
            }
            if (c == '=' && i + 1 < len && input.charAt(i + 1) == '=') {
                tokens.add(new Token(TokenType.OP, "=="));
                i += 2;
                continue;
            }
            if (c == '!' && i + 1 < len && input.charAt(i + 1) == '=') {
                tokens.add(new Token(TokenType.OP, "!="));
                i += 2;
                continue;
            }
            if (c == '>' && i + 1 < len && input.charAt(i + 1) == '=') {
                tokens.add(new Token(TokenType.OP, ">="));
                i += 2;
                continue;
            }
            if (c == '<' && i + 1 < len && input.charAt(i + 1) == '=') {
                tokens.add(new Token(TokenType.OP, "<="));
                i += 2;
                continue;
            }
            if (c == '>' || c == '<') {
                tokens.add(new Token(TokenType.OP, String.valueOf(c)));
                i++;
                continue;
            }
            if ((c == '-' && i + 1 < len && Character.isDigit(input.charAt(i + 1))) || Character.isDigit(c)) {
                int start = i;
                i++;
                while (i < len && Character.isDigit(input.charAt(i))) {
                    i++;
                }
                if (i < len && Character.isLetter(input.charAt(i))) {
                    throw MetadataFieldRegistry.invalidFilter(
                            "Invalid token near '" + input.substring(start, Math.min(len, i + 5)) + "'");
                }
                tokens.add(new Token(TokenType.NUMBER, input.substring(start, i)));
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                int start = i;
                i++;
                while (i < len && (Character.isLetterOrDigit(input.charAt(i)) || input.charAt(i) == '_')) {
                    i++;
                }
                tokens.add(new Token(TokenType.IDENT, input.substring(start, i)));
                continue;
            }

            throw MetadataFieldRegistry.invalidFilter("Unsupported character '" + c + "' in filter expression");
        }
        return tokens;
    }

    private static final class Parser {
        private final List<Token> tokens;
        private int pos = 0;

        private Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        boolean hasNext() {
            return pos < tokens.size();
        }

        Token peek() {
            return tokens.get(pos);
        }

        Token next() {
            return tokens.get(pos++);
        }

        MetadataFilter parseOr(int depth) {
            checkDepth(depth);
            List<MetadataFilter> branches = new ArrayList<>();
            branches.add(parseAnd(depth + 1));
            while (hasNext() && isKeyword(peek(), "OR")) {
                next();
                branches.add(parseAnd(depth + 1));
            }
            return branches.size() == 1 ? branches.get(0) : new FilterGroup(LogicalOperator.OR, List.copyOf(branches));
        }

        MetadataFilter parseAnd(int depth) {
            checkDepth(depth);
            List<MetadataFilter> terms = new ArrayList<>();
            terms.add(parsePrimary(depth + 1));
            while (hasNext() && isKeyword(peek(), "AND")) {
                next();
                terms.add(parsePrimary(depth + 1));
            }
            return terms.size() == 1 ? terms.get(0) : new FilterGroup(LogicalOperator.AND, List.copyOf(terms));
        }

        MetadataFilter parsePrimary(int depth) {
            checkDepth(depth);
            if (!hasNext()) {
                throw MetadataFieldRegistry.invalidFilter("Unexpected end of filter expression");
            }
            Token token = peek();
            if (token.type() == TokenType.LPAREN) {
                next();
                if (hasNext() && peek().type() == TokenType.RPAREN) {
                    throw MetadataFieldRegistry.invalidFilter("Empty parentheses '()' are not allowed in filter expression");
                }
                MetadataFilter inner = parseOr(depth + 1);
                if (!hasNext() || peek().type() != TokenType.RPAREN) {
                    throw MetadataFieldRegistry.invalidFilter("Missing closing ')' in filter expression");
                }
                next();
                return inner;
            }
            return parseCondition();
        }

        FilterCondition parseCondition() {
            if (!hasNext() || peek().type() != TokenType.IDENT) {
                throw MetadataFieldRegistry.invalidFilter(
                        "Expected metadata field name" + (hasNext() ? " near '" + peek().value() + "'" : ""));
            }
            String field = next().value();
            var fieldType = MetadataFieldRegistry.requireValidField(field);

            if (!hasNext()) {
                throw MetadataFieldRegistry.invalidFilter("Expected comparison operator after field '" + field + "'");
            }
            Token opToken = next();
            Optional<FilterOperator> maybeOp = (opToken.type() == TokenType.OP || opToken.type() == TokenType.IDENT)
                    ? FilterOperator.fromToken(opToken.value())
                    : Optional.empty();
            FilterOperator operator = maybeOp.orElseThrow(() -> MetadataFieldRegistry.invalidFilter(
                    "Invalid or non-whitelisted operator '" + opToken.value() + "' on field '" + field + "'"));

            MetadataFieldRegistry.requireValidOperator(field, fieldType, operator);

            Object rawValue = operator.isMultiValue() ? parseValueList() : parseSingleValue();
            Object typedValue = MetadataFieldRegistry.validateAndConvertValue(field, fieldType, operator, rawValue);
            return new FilterCondition(field, operator, typedValue);
        }

        Object parseSingleValue() {
            if (!hasNext()) {
                throw MetadataFieldRegistry.invalidFilter("Expected value in filter condition");
            }
            Token token = next();
            if (token.type() == TokenType.STRING) {
                return token.value();
            }
            if (token.type() == TokenType.NUMBER) {
                return Long.parseLong(token.value());
            }
            throw MetadataFieldRegistry.invalidFilter(
                    "Expected string (in quotes) or integer value, got '" + token.value() + "'");
        }

        List<Object> parseValueList() {
            if (!hasNext() || peek().type() != TokenType.LBRACKET) {
                throw MetadataFieldRegistry.invalidFilter("Expected '[' to start value list for IN/NIN operator");
            }
            next();
            List<Object> values = new ArrayList<>();
            if (hasNext() && peek().type() == TokenType.RBRACKET) {
                throw MetadataFieldRegistry.invalidFilter("Value list '[]' must not be empty");
            }
            values.add(parseSingleValue());
            while (hasNext() && peek().type() == TokenType.COMMA) {
                next();
                values.add(parseSingleValue());
            }
            if (!hasNext() || peek().type() != TokenType.RBRACKET) {
                throw MetadataFieldRegistry.invalidFilter("Expected ']' to close value list");
            }
            next();
            return values;
        }

        private static boolean isKeyword(Token token, String keyword) {
            return token.type() == TokenType.IDENT && keyword.equalsIgnoreCase(token.value());
        }

        private static void checkDepth(int depth) {
            if (depth > MAX_AST_DEPTH) {
                throw MetadataFieldRegistry.invalidFilter(
                        "Filter expression nesting exceeds maximum depth of " + MAX_AST_DEPTH);
            }
        }
    }
}
