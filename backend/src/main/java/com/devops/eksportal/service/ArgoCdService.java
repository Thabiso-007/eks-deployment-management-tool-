package com.devops.eksportal.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * ArgoCD API integration: triggered after a Helm values commit so the target
 * EKS environment reconciles the new ingress / image tag.
 */
@Slf4j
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
            log.info("ArgoCD sync requested app={}", applicationName);
            argoCdRestClient.post()
                    .uri("/api/v1/applications/{name}/sync", applicationName)
                    .header("Content-Type", "application/json")
                    .body("{\"prune\":false,\"dryRun\":false}")
                    .retrieve()
                    .toBodilessEntity();
            log.info("ArgoCD sync triggered app={}", applicationName);
            return "SYNC_TRIGGERED";
        } catch (Exception ex) {
            log.warn("ArgoCD sync failed app={} reason={}", applicationName, ex.getMessage());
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
            ArgoStatus argoStatus = new ArgoStatus(
                    status.path("sync").path("status").asText("Unknown"),
                    status.path("health").path("status").asText("Unknown"),
                    status.path("sync").path("revision").asText("")
            );
            log.debug("ArgoCD status app={} sync={} health={} revision={}", applicationName,
                    argoStatus.syncStatus(), argoStatus.healthStatus(), argoStatus.revision());
            return argoStatus;
        } catch (Exception ex) {
            log.warn("ArgoCD status unavailable app={}: {}", applicationName, ex.getMessage());
            return new ArgoStatus("Unavailable", "Unknown", "");
        }
    }
}
