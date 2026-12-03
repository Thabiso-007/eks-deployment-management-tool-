package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.ContainerImageEntryDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Qualifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads published image versions from GitHub Container Registry (GHCR) so the developer
 * can see which builds exist, and pairs that with the live EKS image to know what is running.
 */
@Service
public class GhcrImageService {

    private static final int MAX_IMAGES = 5;

    private final RestClient githubRestClient;
    private final ObjectMapper objectMapper;

    public GhcrImageService(@Qualifier("githubRestClient") RestClient githubRestClient, ObjectMapper objectMapper) {
        this.githubRestClient = githubRestClient;
        this.objectMapper = objectMapper;
    }

    /**
     * @param owner GitHub org/user that owns the GHCR package
     * @param packageName container package name without the "ghcr.io/owner/" prefix
     */
    public List<ContainerImageEntryDto> recentImages(String owner, String packageName, String runningImage) {
        List<ContainerImageEntryDto> entries = new ArrayList<>();
        try {
            String body = githubRestClient.get()
                    .uri("/orgs/{owner}/packages/container/{package}/versions?per_page=10", owner, packageName)
                    .header("Accept", "application/vnd.github+json")
                    .retrieve()
                    .body(String.class);

            JsonNode versions = objectMapper.readTree(body);
            for (JsonNode version : versions) {
                if (entries.size() >= MAX_IMAGES) {
                    break;
                }
                List<String> tags = new ArrayList<>();
                JsonNode metadataTags = version.path("metadata").path("container").path("tags");
                metadataTags.forEach(tag -> tags.add(tag.asText()));

                String tag = tags.isEmpty() ? "sha-" + version.path("name").asText().substring(0, 7) : tags.getFirst();
                String updated = version.path("updated_at").asText(Instant.now().toString());
                String fullRef = "ghcr.io/" + owner + "/" + packageName + ":" + tag;

                entries.add(new ContainerImageEntryDto(
                        tag,
                        version.path("name").asText(),
                        fullRef,
                        Instant.parse(updated),
                        gitShaFromLabels(version),
                        "github-actions[bot]",
                        "https://github.com/" + owner + "/" + packageName + "/pkgs/container/" + packageName,
                        runningImage != null && runningImage.endsWith(":" + tag)
                ));
            }
        } catch (Exception ex) {
            // Token missing or package private: fall back to live cluster information only.
            if (runningImage != null) {
                entries.add(entryFromRunningImage(runningImage));
            }
        }

        if (entries.isEmpty() && runningImage != null) {
            entries.add(entryFromRunningImage(runningImage));
        }
        return entries.stream().limit(MAX_IMAGES).toList();
    }

    private ContainerImageEntryDto entryFromRunningImage(String runningImage) {
        String tag = runningImage.contains(":") ? runningImage.substring(runningImage.lastIndexOf(':') + 1) : "latest";
        return new ContainerImageEntryDto(
                tag, null, runningImage, Instant.now(), null, "unknown", null, true
        );
    }

    private String gitShaFromLabels(JsonNode version) {
        JsonNode labels = version.path("metadata").path("container").path("labels");
        for (String key : new String[]{"org.opencontainers.image.revision", "revision", "git_sha"}) {
            if (labels.has(key)) {
                return labels.get(key).asText();
            }
        }
        return null;
    }
}
