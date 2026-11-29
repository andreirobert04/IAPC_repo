package com.genai.first.retrievalpre.client;

import com.genai.first.retrievalpre.filter.FilterCondition;
import com.genai.first.retrievalpre.filter.FilterGroup;
import com.genai.first.retrievalpre.filter.FilterOperator;
import com.genai.first.retrievalpre.filter.LogicalOperator;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RetrievalPostClientTest {

    @Test
    void failsClearlyWhenRetrievalPostIsNotRegisteredInEureka() {
        var loadBalancerClient = mock(LoadBalancerClient.class);
        when(loadBalancerClient.choose("retrieval-post")).thenReturn(null);
        var client = new RetrievalPostClient(loadBalancerClient);

        assertThatThrownBy(() -> client.ask("question", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("retrieval-post");
    }

    @Test
    void omitsFilterParamWhenFilterIsNull() {
        var loadBalancerClient = mock(LoadBalancerClient.class);
        when(loadBalancerClient.choose("retrieval-post"))
                .thenReturn(new DefaultServiceInstance("rp-1", "retrieval-post", "localhost", 8086, false));

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var client = new RetrievalPostClient(loadBalancerClient, builder.build());

        server.expect(requestTo("http://localhost:8086/api/internal-qa/ask"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.TEXT_PLAIN))
                .andExpect(content().string("incident policy"))
                .andRespond(withSuccess("Answer [policy_incidentmanagement.pdf:1]", MediaType.TEXT_PLAIN));

        String answer = client.ask("incident policy", null);

        assertThat(answer).isEqualTo("Answer [policy_incidentmanagement.pdf:1]");
        server.verify();
    }

    @Test
    void serializesValidatedFilterObjectWithoutRawPassthrough() {
        var loadBalancerClient = mock(LoadBalancerClient.class);
        when(loadBalancerClient.choose("retrieval-post"))
                .thenReturn(new DefaultServiceInstance("rp-1", "retrieval-post", "localhost", 8086, false));

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var client = new RetrievalPostClient(loadBalancerClient, builder.build());

        var filter = new FilterGroup(
                LogicalOperator.AND,
                List.of(
                        new FilterCondition("source", FilterOperator.EQ, "access_control_matrix.pdf"),
                        new FilterCondition("page", FilterOperator.GTE, 1L)
                )
        );

        server.expect(requestTo("http://localhost:8086/api/internal-qa/ask?filter=source%20%3D%3D%20'access_control_matrix.pdf'%20AND%20page%20%3E%3D%201"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.TEXT_PLAIN))
                .andExpect(content().string("admin roles"))
                .andRespond(withSuccess("Admins [access_control_matrix.pdf:1]", MediaType.TEXT_PLAIN));

        String answer = client.ask("admin roles", filter);

        assertThat(answer).isEqualTo("Admins [access_control_matrix.pdf:1]");
        server.verify();
    }
}
