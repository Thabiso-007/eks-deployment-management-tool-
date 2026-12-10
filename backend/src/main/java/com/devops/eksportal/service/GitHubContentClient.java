package com.devops.eksportal.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Thin GitHub REST client used by the portal to read and write Helm values files
 * (the GitOps source of truth watched by ArgoCD) and to inspect GitHub Actions workflows.
 */
@Slf4j
@Service
public class GitHubContentClient {

    private final RestClient githubRestClient;
    private final ObjectMapper objectMapper;

    public GitHubContentClient(@Qualifier("githubRestClient") RestClient githubRestClient, ObjectMapper objectMapper) {
        this.githubRestClient = githubRestClient;
        this.objectMapper = objectMapper;
    }

    public record FileContent(String path, String sha, String decodedContent, String htmlUrl) {}

    public record CommitResult(String commitSha, String htmlUrl) {}

    public FileContent readFile(String owner, String repo, String path, String branch) {
        String url = "/repos/" + owner + "/" + repo + "/contents/" + encodePath(path)
                + "?ref=" + branch;
        try {
            String body = githubRestClient.get()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);

            JsonNode node = objectMapper.readTree(body);
            String encoded = node.path("content").asText("");
            String decoded = new String(Base64.getMimeDecoder().decode(encoded), StandardCharsets.UTF_8);
            FileContent content = new FileContent(path, node.path("sha").asText(), decoded,
                    node.path("html_url").asText());
            log.debug("GitHub read {}/{} path={} ref={} sha={} bytes={}",
                    owner, repo, path, branch, content.sha(), decoded.length());
            return content;
        } catch (Exception ex) {
            log.warn("GitHub read failed {}/{} path={} ref={}: {}", owner, repo, path, branch, ex.getMessage());
            throw new GitHubContentException("Unable to read " + path + " from " + owner + "/" + repo, ex);
        }
    }

    public CommitResult writeFile(String owner, String repo, String path, String branch,
                                  String newContent, String commitMessage) {
        FileContent current = readFile(owner, repo, path, branch);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", commitMessage);
        payload.put("content", Base64.getEncoder().encodeToString(newContent.getBytes(StandardCharsets.UTF_8)));
        payload.put("sha", current.sha());
        payload.put("branch", branch);

        try {
            String body = githubRestClient.put()
                    .uri("/repos/" + owner + "/" + repo + "/contents/" + encodePath(path))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);

            JsonNode node = objectMapper.readTree(body);
            CommitResult commit = new CommitResult(
                    node.path("commit").path("sha").asText(),
                    node.path("content").path("html_url").asText(current.htmlUrl())
            );
            log.info("GitHub commit {}/{} path={} ref={} commit={} message=\"{}\"",
                    owner, repo, path, branch, commit.commitSha(), commitMessage);
            return commit;
        } catch (Exception ex) {
            log.error("GitHub commit failed {}/{} path={} ref={}: {}", owner, repo, path, branch, ex.getMessage());
            throw new GitHubContentException("Unable to update " + path + " in " + owner + "/" + repo, ex);
        }
    }

    private String encodePath(String path) {
        StringBuilder encoded = new StringBuilder();
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            if (!encoded.isEmpty()) {
                encoded.append('/');
            }
            encoded.append(java.net.URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return encoded.toString();
    }

    public static class GitHubContentException extends RuntimeException {
        public GitHubContentException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
