package com.genai.first.retrievalpre.filter;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetadataFilterSerializerTest {

    @Test
    void returnsNullForNullFilter() {
        assertThat(MetadataFilterSerializer.toFilterExpression(null)).isNull();
    }

    @Test
    void serializesNestedAndOrAndInExpressionsFromValidatedAst() {
        var filter = new FilterGroup(
                LogicalOperator.AND,
                List.of(
                        new FilterGroup(
                                LogicalOperator.OR,
                                List.of(
                                        new FilterCondition("source", FilterOperator.EQ, "access_control_matrix.pdf"),
                                        new FilterCondition("doc_type", FilterOperator.IN, List.of("scope_roles", "secure_development"))
                                )
                        ),
                        new FilterCondition("page", FilterOperator.GTE, 1L)
                )
        );

        String expression = MetadataFilterSerializer.toFilterExpression(filter);

        assertThat(expression).isEqualTo(
                "(source == 'access_control_matrix.pdf' OR doc_type IN ['scope_roles', 'secure_development']) AND page >= 1"
        );
    }

    @Test
    void escapesSingleQuotesAndBackslashesInStringValues() {
        var filter = new FilterCondition("source", FilterOperator.EQ, "team's\\policy.pdf");

        assertThat(MetadataFilterSerializer.toFilterExpression(filter))
                .isEqualTo("source == 'team\\'s\\\\policy.pdf'");
    }

    @Test
    void rejectsNonWhitelistedFieldDefensively() {
        var badFilter = new FilterCondition("hacked_field", FilterOperator.EQ, "val");

        assertThatThrownBy(() -> MetadataFilterSerializer.toFilterExpression(badFilter))
                .isInstanceOf(InvalidFilterException.class);
    }
}
