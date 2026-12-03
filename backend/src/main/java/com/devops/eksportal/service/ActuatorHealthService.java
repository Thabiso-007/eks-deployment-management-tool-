package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.ActuatorHealthDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runs the Spring Boot Actuator health check that every generated ALB ingress relies on.
 *
 * <p>The probe targets the service in-cluster (service.namespace.svc.cluster.local) rather than the
 * public ALB, so a developer can distinguish “the pod is not healthy” from “the load balancer or
 * certificate is misconfigured”. The same path/thresholds are written into the Helm values as
 * {@code alb.ingress.kubernetes.io/healthcheck-path} and friends.</p>
 */
@Service
public class ActuatorHealthService {

    private static final Logger log = LoggerFactory.getLogger(ActuatorHealthService.class);

    private static final String ALB_INTERVAL = "15";
    private static final String ALB_TIMEOUT = "5";
    private static final String ALB_HEALTHY_THRESHOLD = "2";
    private static final String ALB_UNHEALTHY_THRESHOLD = "3";
    private static final String ALB_SUCCESS_CODES = "200-399";

    private final ObjectMapper objectMapper;

    @Value("${devops.health.connect-timeout-ms:3000}")
    private long connectTimeoutMs;

    @Value("${devops.health.request-timeout-ms:4000}")
    private long requestTimeoutMs;

    @Value("${devops.health.default-path:/actuator/health}")
    private String defaultHealthPath;

    private HttpClient httpClient;

    public ActuatorHealthService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void init() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public ActuatorHealthDto probe(RegisteredRepository repository, EnvironmentName environment, String overridePath) {
        String healthPath = normalizePath(overridePath != null && !overridePath.isBlank()
                ? overridePath
                : repository.getHealthCheckPath());
        int port = repository.getServicePort() != null ? repository.getServicePort() : 8080;
        String url = "http://" + repository.getServiceName() + "." + environment.getDefaultNamespace()
                + ".svc.cluster.local:" + port + healthPath;

        long startedAt = System.nanoTime();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .header("Accept", "application/json")
                    .header("User-Agent", "eks-devops-portal/1.0")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = (System.nanoTime() - startedAt) / 1_000_000;
            String status = extractStatus(response.body());
            boolean healthy = response.statusCode() >= 200 && response.statusCode() < 400
                    && ("UP".equalsIgnoreCase(status) || "UNKNOWN".equalsIgnoreCase(status) || status == null);

            log.info("Actuator probe {}/{} path={} status={} http={} latency={}ms healthy={}",
                    repository.getServiceName(), environment.getSlug(), healthPath, status,
                    response.statusCode(), latencyMs, healthy);

            return new ActuatorHealthDto(
                    repository.getServiceName(),
                    environment.getSlug(),
                    url,
                    healthPath,
                    response.statusCode(),
                    status != null ? status : (healthy ? "UP" : "DOWN"),
                    latencyMs,
                    healthy,
                    Instant.now().toString(),
                    summarize(response.body()),
                    albHealthCheck(healthPath)
            );
        } catch (Exception ex) {
            long latencyMs = (System.nanoTime() - startedAt) / 1_000_000;
            log.warn("Actuator probe failed {}/{} path={} url={} after {}ms: {}",
                    repository.getServiceName(), environment.getSlug(), healthPath, url, latencyMs, ex.getMessage());

            return new ActuatorHealthDto(
                    repository.getServiceName(),
                    environment.getSlug(),
                    url,
                    healthPath,
                    0,
                    "UNREACHABLE",
                    latencyMs,
                    false,
                    Instant.now().toString(),
                    "Connection failed: " + ex.getClass().getSimpleName() + " — " + ex.getMessage(),
                    albHealthCheck(healthPath)
            );
        }
    }

    public Map<String, String> albHealthCheck(String healthPath) {
        Map<String, String> alb = new LinkedHashMap<>();
        alb.put("alb.ingress.kubernetes.io/healthcheck-path", normalizePath(healthPath));
        alb.put("alb.ingress.kubernetes.io/healthcheck-interval-seconds", ALB_INTERVAL);
        alb.put("alb.ingress.kubernetes.io/healthcheck-timeout-seconds", ALB_TIMEOUT);
        alb.put("alb.ingress.kubernetes.io/healthy-threshold-count", ALB_HEALTHY_THRESHOLD);
        alb.put("alb.ingress.kubernetes.io/unhealthy-threshold-count", ALB_UNHEALTHY_THRESHOLD);
        alb.put("alb.ingress.kubernetes.io/success-codes", ALB_SUCCESS_CODES);
        alb.put("alb.ingress.kubernetes.io/healthcheck-protocol", "HTTP");
        return alb;
    }

    public String normalizePath(String path) {
        String fallback = defaultHealthPath != null && !defaultHealthPath.isBlank()
                ? defaultHealthPath : "/actuator/health";
        String candidate = path != null && !path.isBlank() ? path.trim() : fallback;
        return candidate.startsWith("/") ? candidate : "/" + candidate;
    }

    private String extractStatus(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            return root.path("status").asText(null);
        } catch (Exception ex) {
            return null;
        }
    }

    private String summarize(String body) {
        if (body == null || body.isBlank()) {
            return "empty response body";
        }
        String compact = body.replaceAll("\\s+", " ").trim();
        return compact.length() > 400 ? compact.substring(0, 400) + "…" : compact;
    }
}
