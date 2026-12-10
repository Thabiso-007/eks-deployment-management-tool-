package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.ContainerImageEntryDto;
import com.devops.eksportal.dto.PortalDtos.ImageRollbackRequest;
import com.devops.eksportal.dto.PortalDtos.RollbackResultDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.model.ServiceArchitectureType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Rollback is a values-file commit, so the important behaviour to lock down is the guard: only a tag
 * that EKS reports for that environment may be rolled back to.
 */
class ImageRollbackServiceTest {

    private static final String REPOSITORY = "jfrog.example.com/docker-local/payments-api";

    private final HelmValuesGitOpsService gitOps = mock(HelmValuesGitOpsService.class);
    private final ImageHistoryService imageHistory = mock(ImageHistoryService.class);
    private final KubernetesEksService kubernetes = mock(KubernetesEksService.class);
    private final ArgoCdService argoCd = mock(ArgoCdService.class);
    private final AuditLog audit = mock(AuditLog.class);

    private final ImageRollbackService service =
            new ImageRollbackService(gitOps, imageHistory, kubernetes, argoCd, audit);

    private final RegisteredRepository repo = repository();

    @Test
    void rejectsATagThatNeverRanInTheEnvironment() {
        when(gitOps.requireService("payments-api")).thenReturn(repo);
        when(kubernetes.describeWorkload("eks-dev-sandbox", "dev-ns", "payments-api")).thenReturn(live());
        when(imageHistory.images(eq(repo), eq(EnvironmentName.DEV), any())).thenReturn(List.of(image("2.14.3", true)));

        assertThatThrownBy(() -> service.rollback(
                new ImageRollbackRequest("payments-api", "dev", "9.9.9", "typo", false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("never ran in dev");

        verify(gitOps, never()).setImageTag(any(), any(), any(), any());
    }

    @Test
    void explainsWhenTheEnvironmentHasNoHistoryAtAll() {
        when(gitOps.requireService("payments-api")).thenReturn(repo);
        when(kubernetes.describeWorkload("eks-dev-sandbox", "dev-ns", "payments-api")).thenReturn(live());
        when(imageHistory.images(eq(repo), eq(EnvironmentName.DEV), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.rollback(
                new ImageRollbackRequest("payments-api", "dev", "2.14.3", null, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no deployment history");
    }

    @Test
    void rewritesTheValuesTagWhenTheTagIsPartOfTheHistory() {
        when(gitOps.requireService("payments-api")).thenReturn(repo);
        when(kubernetes.describeWorkload("eks-dev-sandbox", "dev-ns", "payments-api")).thenReturn(live());
        when(imageHistory.images(eq(repo), eq(EnvironmentName.DEV), any()))
                .thenReturn(List.of(image("2.14.3", true), image("2.14.2", false)));
        when(gitOps.setImageTag(repo, EnvironmentName.DEV, "2.14.2", "regression")).thenReturn("commit-sha");
        when(gitOps.resolveValuesPath(repo, EnvironmentName.DEV))
                .thenReturn(".sub/nucleus/payments-api/charts/values-dev.yaml");

        RollbackResultDto result = service.rollback(
                new ImageRollbackRequest("payments-api", "dev", "2.14.2", "regression", false));

        assertThat(result.previousTag()).isEqualTo("2.14.3");
        assertThat(result.rolledBackToTag()).isEqualTo("2.14.2");
        assertThat(result.gitCommitSha()).isEqualTo("commit-sha");
        assertThat(result.helmValuesFile()).isEqualTo(".sub/nucleus/payments-api/charts/values-dev.yaml");
        assertThat(result.argoSyncStatus()).isEqualTo("COMMIT_PUSHED");
        verify(audit).rollback("payments-api", "dev", "2.14.3", "2.14.2", "commit-sha", "regression");
    }

    private static KubernetesEksService.LiveWorkload live() {
        return new KubernetesEksService.LiveWorkload(
                "dev-ns", "eks-dev-sandbox", REPOSITORY + ":2.14.3", "sha256:aaa", 2, 2, "payments-api-6f8c9", true);
    }

    private static ContainerImageEntryDto image(String tag, boolean running) {
        return new ContainerImageEntryDto(
                tag, "sha256:" + tag, REPOSITORY + ":" + tag, Instant.parse("2026-12-01T10:00:00Z"),
                null, "ArgoCD", null, running);
    }

    private static RegisteredRepository repository() {
        RegisteredRepository repository = new RegisteredRepository();
        repository.setServiceName("payments-api");
        repository.setArchitectureType(ServiceArchitectureType.MICROSERVICE);
        repository.setGithubRepoUrl("https://github.com/enterprise-org/payments-api");
        repository.setHelmValuesPathPattern(".sub/nucleus/{service}/charts/values-{env}.yaml");
        repository.setImageRepository(REPOSITORY);
        repository.setArgoAppPrefix("payments-api");
        return repository;
    }
}
