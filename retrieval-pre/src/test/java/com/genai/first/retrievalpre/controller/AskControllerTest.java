package com.genai.first.retrievalpre.controller;

import com.genai.first.retrievalpre.client.RetrievalPostClient;
import com.genai.first.retrievalpre.filter.FilterCondition;
import com.genai.first.retrievalpre.filter.FilterGroup;
import com.genai.first.retrievalpre.filter.FilterOperator;
import com.genai.first.retrievalpre.filter.LogicalOperator;
import com.genai.first.retrievalpre.filter.MetadataFilterParser;
import com.genai.first.retrievalpre.service.QueryPreprocessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AskControllerTest {

    private RetrievalPostClient retrievalPostClient;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        retrievalPostClient = mock(RetrievalPostClient.class);
        var controller = new AskController(
                new QueryPreprocessor(),
                new MetadataFilterParser(),
                retrievalPostClient
        );
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void standardFlowWhenNoFilterProvided() throws Exception {
        when(retrievalPostClient.ask(eq("What is the incident policy"), isNull()))
                .thenReturn("Answer [policy_incidentmanagement.pdf:1]");

        mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("  Please tell me What is the incident policy???  "))
                .andExpect(status().isOk())
                .andExpect(content().string("Answer [policy_incidentmanagement.pdf:1]"));

        verify(retrievalPostClient).ask("What is the incident policy", null);
    }

    @Test
    void passesValidatedMultiVariableFilterObject() throws Exception {
        var expectedFilter = new FilterGroup(
                LogicalOperator.AND,
                List.of(
                        new FilterCondition("source", FilterOperator.EQ, "access_control_matrix.pdf"),
                        new FilterCondition("page", FilterOperator.GTE, 1L)
                )
        );
        when(retrievalPostClient.ask("who has admin access", expectedFilter)).thenReturn("Admins [access_control_matrix.pdf:1]");

        mockMvc.perform(post("/api/ask")
                        .queryParam("source", "access_control_matrix.pdf")
                        .queryParam("page", "gte:1")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("Can you tell me who has admin access?"))
                .andExpect(status().isOk())
                .andExpect(content().string("Admins [access_control_matrix.pdf:1]"));

        verify(retrievalPostClient).ask("who has admin access", expectedFilter);
    }

    @Test
    void returns400ListingValidFieldsForInvalidUrlParam() throws Exception {
        mockMvc.perform(post("/api/ask")
                        .queryParam("non_existent_field", "value")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("What is the policy?"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid metadata filter"))
                .andExpect(jsonPath("$.validFields", hasItem("source")))
                .andExpect(jsonPath("$.validFields", hasItem("page")))
                .andExpect(jsonPath("$.validFields", hasItem("version")))
                .andExpect(jsonPath("$.validOperators", hasItem("==")))
                .andExpect(jsonPath("$.validOperators", hasItem("AND")));

        verifyNoInteractions(retrievalPostClient);
    }

    @Test
    void returns400ListingValidFieldsForInvalidFilterOperator() throws Exception {
        mockMvc.perform(post("/api/ask")
                        .queryParam("filter", "source LIKE 'access%'")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("What is the policy?"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validFields", hasItem("source")))
                .andExpect(jsonPath("$.validOperators", hasItem("IN")));

        verifyNoInteractions(retrievalPostClient);
    }

    @Test
    void returns503WhenRetrievalPostIsUnavailable() throws Exception {
        when(retrievalPostClient.ask("What is the policy", null))
                .thenThrow(new IllegalStateException("No instance of retrieval-post is registered in Eureka"));

        mockMvc.perform(post("/api/ask")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("What is the policy?"))
                .andExpect(status().isServiceUnavailable());
    }
}
