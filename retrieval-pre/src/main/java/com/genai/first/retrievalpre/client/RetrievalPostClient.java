package com.genai.first.retrievalpre.client;

import com.genai.first.retrievalpre.filter.MetadataFilter;
import com.genai.first.retrievalpre.filter.MetadataFilterSerializer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Calls retrieval-post by its Eureka service name (no hardcoded host/port).
 * LoadBalancerClient asks Eureka for the registered instances and picks one.
 */
@Slf4j
@Component
public class RetrievalPostClient {

    private static final String SERVICE_ID = "retrieval-post";

    private final LoadBalancerClient loadBalancerClient;
    private final RestClient restClient;

    @Autowired
    public RetrievalPostClient(LoadBalancerClient loadBalancerClient) {
        this(loadBalancerClient, RestClient.create());
    }

    RetrievalPostClient(LoadBalancerClient loadBalancerClient, RestClient restClient) {
        this.loadBalancerClient = loadBalancerClient;
        this.restClient = restClient;
    }

    public String ask(String query, MetadataFilter filter) {
        ServiceInstance instance = loadBalancerClient.choose(SERVICE_ID);
        if (instance == null) {
            throw new IllegalStateException("No instance of " + SERVICE_ID + " is registered in Eureka");
        }
        log.info("Resolved {} via Eureka -> {}", SERVICE_ID, instance.getUri());

        var uri = UriComponentsBuilder.fromUri(instance.getUri())
                .path("/api/internal-qa/ask");
        String serializedFilter = MetadataFilterSerializer.toFilterExpression(filter);
        if (serializedFilter != null && !serializedFilter.isBlank()) {
            uri.queryParam("filter", serializedFilter);
        }

        return restClient.post()
                .uri(uri.build().encode().toUri())
                .contentType(MediaType.TEXT_PLAIN)
                .body(query)
                .retrieve()
                .body(String.class);
    }
}
