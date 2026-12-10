package com.devops.eksportal.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Qualifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * GitHub Actions read model: the latest workflow run for a repository, used to prove which
 * commit produced the image currently referenced by the Helm values.
 */
@Slf4j
@Service
public class GitHubActionsService {

    private final RestClient githubRestClient;
    private final ObjectMapper objectMapper;

    public GitHubActionsService(@Qualifier("githubRestClient") RestClient githubRestClient, ObjectMapper objectMapper) {
        this.githubRestClient = githubRestClient;
        this.objectMapper = objectMapper;
    }

    public record LatestRun(String workflowName, String branch, String commitSha, String status,
                            String conclusion, Instant updatedAt, String htmlUrl) {}

    public LatestRun latestRun(String owner, String repo, String branch) {
        try {
            String body = githubRestClient.get()
                    .uri("/repos/" + owner + "/" + repo + "/actions/runs?branch=" + branch + "&per_page=1")
                    .retrieve()
                    .body(String.class);

            JsonNode runs = objectMapper.readTree(body).path("workflow_runs");
            if (!runs.isArray() || runs.isEmpty()) {
                log.debug("No GitHub Actions runs for {}/{} branch={}", owner, repo, branch);
                return empty();
            }
            JsonNode run = runs.get(0);
            LatestRun latest = new LatestRun(
                    run.path("name").asText("workflow"),
                    run.path("head_branch").asText(branch),
                    run.path("head_sha").asText(""),
                    run.path("status").asText("unknown"),
                    run.path("conclusion").asText("pending"),
                    Instant.parse(run.path("updated_at").asText(Instant.now().toString())),
                    run.path("html_url").asText("")
            );
            log.debug("GitHub Actions run {}/{} branch={} workflow={} status={} conclusion={} sha={}",
                    owner, repo, branch, latest.workflowName(), latest.status(), latest.conclusion(),
                    latest.commitSha());
            return latest;
        } catch (Exception ex) {
            log.warn("GitHub Actions lookup failed {}/{} branch={}: {}", owner, repo, branch, ex.getMessage());
            return empty();
        }
    }

    private LatestRun empty() {
        return new LatestRun("build-and-deploy.yml", "main", "", "unknown", "unknown", Instant.now(), "");
    }

    public List<LatestRun> latestRuns(List<String[]> repositories, String branch) {
        List<LatestRun> runs = new ArrayList<>();
        for (String[] coords : repositories) {
            runs.add(latestRun(coords[0], coords[1], branch));
        }
        return runs;
    }
}
