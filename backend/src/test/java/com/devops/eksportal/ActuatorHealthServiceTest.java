package com.devops.eksportal;

import com.devops.eksportal.service.ActuatorHealthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ActuatorHealthServiceTest {

    private final ActuatorHealthService service = new ActuatorHealthService(new ObjectMapper());

    @Test
    void normalisesHealthPaths() {
        assertThat(service.normalizePath("/actuator/health")).isEqualTo("/actuator/health");
        assertThat(service.normalizePath("actuator/health/liveness")).isEqualTo("/actuator/health/liveness");
        assertThat(service.normalizePath("  /actuator/health/readiness  "))
                .isEqualTo("/actuator/health/readiness");
        assertThat(service.normalizePath(null)).isEqualTo("/actuator/health");
        assertThat(service.normalizePath("   ")).isEqualTo("/actuator/health");
    }

    @Test
    void buildsAlbTargetGroupHealthCheckAnnotations() {
        Map<String, String> annotations = service.albHealthCheck("/actuator/health/liveness");

        assertThat(annotations)
                .containsEntry("alb.ingress.kubernetes.io/healthcheck-path", "/actuator/health/liveness")
                .containsEntry("alb.ingress.kubernetes.io/healthcheck-interval-seconds", "15")
                .containsEntry("alb.ingress.kubernetes.io/healthcheck-timeout-seconds", "5")
                .containsEntry("alb.ingress.kubernetes.io/healthy-threshold-count", "2")
                .containsEntry("alb.ingress.kubernetes.io/unhealthy-threshold-count", "3")
                .containsEntry("alb.ingress.kubernetes.io/success-codes", "200-399")
                .containsEntry("alb.ingress.kubernetes.io/healthcheck-protocol", "HTTP");
    }
}
