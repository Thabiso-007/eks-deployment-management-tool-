package com.devops.eksportal.service;

import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Pure unit tests for the GitOps contract: the values path a registered repository resolves to,
 * and the ALB annotation block the portal writes into it.
 */
class HelmValuesGitOpsServiceTest {

    private final HelmValuesGitOpsService gitOps = new HelmValuesGitOpsService(
            mock(RegisteredRepositoryDao.class),
            mock(GitHubContentClient.class),
            mock(ArgoCdService.class),
            mock(ActuatorHealthService.class),
            mock(AuditLog.class));

    @Test
    void resolvesTheEnvironmentPlaceholderInValuesPaths() {
        assertThat(gitOps.resolveValuesPath("helm/values-{env}.yaml", EnvironmentName.DEV))
                .isEqualTo("helm/values-dev.yaml");
        assertThat(gitOps.resolveValuesPath("deploy/helm/values-{environment}.yaml", EnvironmentName.UAT))
                .isEqualTo("deploy/helm/values-uat.yaml");
        assertThat(gitOps.resolveValuesPath("deploy/legacy/values-{env}.yaml", EnvironmentName.PROD))
                .isEqualTo("deploy/legacy/values-prod.yaml");
    }

    @Test
    void resolvesTheServicePlaceholderForTheNucleusLayout() {
        assertThat(gitOps.resolveValuesPath(
                ".sub/nucleus/{service}/charts/values-{env}.yaml", EnvironmentName.DEV, "payments-api"))
                .isEqualTo(".sub/nucleus/payments-api/charts/values-dev.yaml");

        assertThat(gitOps.resolveValuesPath(
                ".sub/nucleus/{service}/charts/values-{env}.yaml", EnvironmentName.PROD, null))
                .isEqualTo(".sub/nucleus/charts/values-prod.yaml");
    }

    @Test
    void resolvesThePathOfARegisteredRepository() {
        RegisteredRepository repository = new RegisteredRepository();
        repository.setServiceName("orders-api");
        repository.setHelmValuesPathPattern(".sub/nucleus/{service}/charts/values-{env}.yaml");

        assertThat(gitOps.resolveValuesPath(repository, EnvironmentName.UAT))
                .isEqualTo(".sub/nucleus/orders-api/charts/values-uat.yaml");
    }

    @Test
    void normalisesAPathPatternThatStartsWithASlash() {
        assertThat(gitOps.resolveValuesPath("/charts/orders/values-{env}.yaml", EnvironmentName.HOTFIX))
                .isEqualTo("charts/orders/values-hotfix.yaml");
    }

    @Test
    void rendersAlbAnnotationsAsAYamlBlock() {
        Map<String, String> annotations = new LinkedHashMap<>();
        annotations.put("alb.ingress.kubernetes.io/scheme", "internet-facing");
        annotations.put("alb.ingress.kubernetes.io/healthcheck-path", "/actuator/health");

        String block = gitOps.buildAlbAnnotationsBlock(annotations);

        assertThat(block)
                .startsWith("  annotations:")
                .contains("    alb.ingress.kubernetes.io/scheme: \"internet-facing\"")
                .contains("    alb.ingress.kubernetes.io/healthcheck-path: \"/actuator/health\"");
    }

    @Test
    void keepsIngressAndImageKeysThroughAParseDumpRoundTrip() {
        Map<String, Object> parsed = HelmValuesGitOpsService.parse("""
                image:
                  repository: jfrog.example.com/docker-local/payments-api
                  tag: "2.14.3"
                ingress:
                  enabled: true
                  annotations:
                    alb.ingress.kubernetes.io/scheme: internal
                """);

        String dumped = HelmValuesGitOpsService.dump(parsed);
        Map<String, Object> reparsed = HelmValuesGitOpsService.parse(dumped);

        assertThat(reparsed).containsKeys("image", "ingress");
        assertThat(dumped).contains("2.14.3").contains("enabled: true");
    }
}
