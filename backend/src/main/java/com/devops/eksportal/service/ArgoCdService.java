package com.devops.eksportal.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * ArgoCD API integration: triggered after a Helm values commit so the target
 * EKS environment reconciles the new ingress / image tag.
 */
@Service
public class ArgoCdService {

    private final RestClient argoCdRestClient;
    private final ObjectMapper objectMapper;

    public ArgoCdService(@Qualifier("argoCdRestClient") RestClient argoCdRestClient, ObjectMapper objectMapper) {
        this.argoCdRestClient = argoCdRestClient;
        this.objectMapper = objectMapper;
    }

    public record ArgoStatus(String syncStatus, String healthStatus, String revision) {}

    public String sync(String applicationName) {
        try {
            argoCdRestClient.post()
                    .uri("/api/v1/applications/{name}/sync", applicationName)
                    .header("Content-Type", "application/json")
                    .body("{\"prune\":false,\"dryRun\":false}")
                    .retrieve()
                    .toBodilessEntity();
            return "SYNC_TRIGGERED";
        } catch (Exception ex) {
            return "SYNC_FAILED: " + ex.getMessage();
        }
    }

    public ArgoStatus status(String applicationName) {
        try {
            String body = argoCdRestClient.get()
                    .uri("/api/v1/applications/{name}", applicationName)
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(body);
            JsonNode status = root.path("status");
            return new ArgoStatus(
                    status.path("sync").path("status").asText("Unknown"),
                    status.path("health").path("status").asText("Unknown"),
                    status.path("sync").path("revision").asText("")
            );
        } catch (Exception ex) {
            return new ArgoStatus("Unavailable", "Unknown", "");
        }
    }
}
