package com.genai.first.retrievalpre.filter;

import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetadataFilterParserTest {

    private final MetadataFilterParser parser = new MetadataFilterParser();

    @Test
    void nullOrEmptyParamsReturnNullForStandardFlow() {
        assertThat(parser.parse(null)).isNull();
        assertThat(parser.parse(new LinkedMultiValueMap<>())).isNull();
    }

    @Test
    void blankFilterParamFallsThroughAsNull() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("filter", "   ");
        assertThat(parser.parse(params)).isNull();
    }

    @Test
    void parsesSingleWhitelistedUrlParam() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("source", "access_control_matrix.pdf");

        MetadataFilter result = parser.parse(params);

        assertThat(result).isEqualTo(new FilterCondition("source", FilterOperator.EQ, "access_control_matrix.pdf"));
    }

    @Test
    void preservesColonsInNonOperatorValuesLikeEmbeddingModel() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("embedding_model", "nomic-embed-text:latest");

        MetadataFilter result = parser.parse(params);

        assertThat(result).isEqualTo(new FilterCondition("embedding_model", FilterOperator.EQ, "nomic-embed-text:latest"));
    }

    @Test
    void parsesOperatorPrefixesInUrlParams() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("page", "gte:2");
        params.add("version", "ne:1");
        params.add("source", "in:access_control_matrix.pdf,scope_roles.pdf");

        MetadataFilter result = parser.parse(params);

        assertThat(result).isInstanceOf(FilterGroup.class);
        FilterGroup group = (FilterGroup) result;
        assertThat(group.logic()).isEqualTo(LogicalOperator.AND);
        assertThat(group.children()).containsExactlyInAnyOrder(
                new FilterCondition("page", FilterOperator.GTE, 2L),
                new FilterCondition("version", FilterOperator.NE, 1L),
                new FilterCondition("source", FilterOperator.IN, List.of("access_control_matrix.pdf", "scope_roles.pdf"))
        );
    }

    @Test
    void parsesMultiVariableOrUsingLogicParam() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("source", "access_control_matrix.pdf");
        params.add("source", "scope_roles.pdf");
        params.add("logic", "OR");

        MetadataFilter result = parser.parse(params);

        assertThat(result).isEqualTo(new FilterGroup(
                LogicalOperator.OR,
                List.of(
                        new FilterCondition("source", FilterOperator.EQ, "access_control_matrix.pdf"),
                        new FilterCondition("source", FilterOperator.EQ, "scope_roles.pdf")
                )
        ));
    }

    @Test
    void parsesStructuredFilterExpressionWithNestedAndOrAndPrecedence() {
        MetadataFilter result = parser.parseExpression(
                "(source == 'policy_incidentmanagement.pdf' OR doc_type == 'secure_development') AND page >= 1"
        );

        assertThat(result).isEqualTo(new FilterGroup(
                LogicalOperator.AND,
                List.of(
                        new FilterGroup(
                                LogicalOperator.OR,
                                List.of(
                                        new FilterCondition("source", FilterOperator.EQ, "policy_incidentmanagement.pdf"),
                                        new FilterCondition("doc_type", FilterOperator.EQ, "secure_development")
                                )
                        ),
                        new FilterCondition("page", FilterOperator.GTE, 1L)
                )
        ));
    }

    @Test
    void andBindsTighterThanOrWithoutParentheses() {
        MetadataFilter result = parser.parseExpression(
                "source == 'a.pdf' OR doc_type == 'b' AND page == 2"
        );

        assertThat(result).isEqualTo(new FilterGroup(
                LogicalOperator.OR,
                List.of(
                        new FilterCondition("source", FilterOperator.EQ, "a.pdf"),
                        new FilterGroup(
                                LogicalOperator.AND,
                                List.of(
                                        new FilterCondition("doc_type", FilterOperator.EQ, "b"),
                                        new FilterCondition("page", FilterOperator.EQ, 2L)
                                )
                        )
                )
        ));
    }

    @Test
    void parsesInAndNinOperatorsInFilterExpression() {
        MetadataFilter result = parser.parseExpression(
                "source IN ['access_control_matrix.pdf', 'scope_roles.pdf'] AND version NIN [2, 3]"
        );

        assertThat(result).isEqualTo(new FilterGroup(
                LogicalOperator.AND,
                List.of(
                        new FilterCondition("source", FilterOperator.IN, List.of("access_control_matrix.pdf", "scope_roles.pdf")),
                        new FilterCondition("version", FilterOperator.NIN, List.of(2L, 3L))
                )
        ));
    }

    @Test
    void rejectsNonWhitelistedFieldInUrlParamAndListsValidFields() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("secret_field", "abc");

        assertThatThrownBy(() -> parser.parse(params))
                .isInstanceOf(InvalidFilterException.class)
                .satisfies(ex -> {
                    InvalidFilterException ife = (InvalidFilterException) ex;
                    assertThat(ife.getValidFields()).contains("source", "doc_id", "version", "page", "doc_type");
                    assertThat(ife.getMessage()).contains("source").contains("version");
                });
    }

    @Test
    void rejectsNonWhitelistedFieldInExpressionAndListsValidFields() {
        assertThatThrownBy(() -> parser.parseExpression("author == 'admin'"))
                .isInstanceOf(InvalidFilterException.class)
                .satisfies(ex -> {
                    InvalidFilterException ife = (InvalidFilterException) ex;
                    assertThat(ife.getValidFields()).containsExactlyInAnyOrder(
                            "checksum", "chunk_index", "doc_id", "doc_type",
                            "embedding_model", "page", "page_number", "source", "version",
                            "source_type", "source_url", "title"
                    );
                });
    }

    @Test
    void rejectsDisallowedOperatorsAndInjectionAttempts() {
        for (String badFilter : List.of(
                "source LIKE 'access%'",
                "source = 'access_control_matrix.pdf'",
                "source == 'a.pdf'; DROP TABLE docs",
                "${T(java.lang.Runtime).getRuntime()}"
        )) {
            assertThatThrownBy(() -> parser.parseExpression(badFilter))
                    .isInstanceOf(InvalidFilterException.class);
        }
    }

    @Test
    void rejectsRangeOperatorOnStringField() {
        assertThatThrownBy(() -> parser.parseExpression("source > 'a.pdf'"))
                .isInstanceOf(InvalidFilterException.class)
                .hasMessageContaining("not allowed for string field 'source'");
    }

    @Test
    void rejectsNonIntegerValueForIntegerField() {
        assertThatThrownBy(() -> parser.parseExpression("page == 'not-a-number'"))
                .isInstanceOf(InvalidFilterException.class)
                .hasMessageContaining("expects an integer value");
    }

    @Test
    void rejectsInvalidLogicAndMalformedSyntax() {
        MultiValueMap<String, String> badLogic = new LinkedMultiValueMap<>();
        badLogic.add("source", "a.pdf");
        badLogic.add("logic", "XOR");
        assertThatThrownBy(() -> parser.parse(badLogic)).isInstanceOf(InvalidFilterException.class);

        for (String badSyntax : List.of(
                "(source == 'a.pdf'",
                "()",
                "source == 'unterminated",
                "source IN []",
                "source == 'a.pdf' AND",
                "a".repeat(MetadataFilterParser.MAX_EXPRESSION_LENGTH + 1)
        )) {
            assertThatThrownBy(() -> parser.parseExpression(badSyntax))
                    .isInstanceOf(InvalidFilterException.class);
        }
    }
}
