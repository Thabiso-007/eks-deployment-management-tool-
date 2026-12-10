package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.ContainerImageEntryDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.model.ServiceArchitectureType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The image history is derived from EKS deployment revisions, so these tests cover the parsing
 * (tag / commit) and the mapping of revisions into the five-slot timeline — including the empty
 * history fallback and the "no image running" contract.
 */
class ImageHistoryServiceTest {

    private static final String REPOSITORY = "jfrog.example.com/docker-local/payments-api";

    private final KubernetesEksService kubernetes = mock(KubernetesEksService.class);
    private final ImageHistoryService service = new ImageHistoryService(kubernetes);
    private final RegisteredRepository repo = repository();

    @Test
    void extractsTheTagFromAnImageReference() {
        assertThat(ImageHistoryService.tagOf(REPOSITORY + ":2.14.3")).isEqualTo("2.14.3");
        assertThat(ImageHistoryService.tagOf("jfrog.example.com:8443/payments-api")).isEqualTo("latest");
        assertThat(ImageHistoryService.tagOf("payments-api")).isEqualTo("latest");
        assertThat(ImageHistoryService.tagOf(null)).isEqualTo("latest");
        assertThat(ImageHistoryService.tagOf("   ")).isEqualTo("latest");
    }

    @Test
    void extractsTheCommitSuffixFromATagWhenThereIsOne() {
        assertThat(ImageHistoryService.commitFromTag("2.14.3-a1b2c3d")).isEqualTo("a1b2c3d");
        assertThat(ImageHistoryService.commitFromTag("sha-A1B2C3D")).isEqualTo("a1b2c3d");
        assertThat(ImageHistoryService.commitFromTag("2.14.3")).isNull();
        assertThat(ImageHistoryService.commitFromTag("latest")).isNull();
        assertThat(ImageHistoryService.commitFromTag(null)).isNull();
    }

    @Test
    void mapsDeploymentRevisionsIntoTheHistoryAndMarksTheRunningImage() {
        when(kubernetes.imageHistory(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn(List.of(
                        revision(REPOSITORY + ":2.15.0", "2.15.0", "sha256:bbb", 12L, "deploy 2.15.0"),
                        revision(REPOSITORY + ":2.14.3", "2.14.3", "sha256:aaa", 11L, null)));

        List<ContainerImageEntryDto> images = service.images(repo, EnvironmentName.DEV, live(REPOSITORY + ":2.14.3"));

        assertThat(images).hasSize(2);
        assertThat(images.getFirst().tag()).isEqualTo("2.15.0");
        assertThat(images.getFirst().currentlyRunning()).isFalse();
        assertThat(images.getFirst().author()).isEqualTo("deploy 2.15.0");
        assertThat(images.get(1).currentlyRunning()).isTrue();
        assertThat(images.get(1).digest()).isEqualTo("sha256:aaa");
        assertThat(images.get(1).fullImageRef()).isEqualTo(REPOSITORY + ":2.14.3");
        assertThat(images.get(1).author()).isEqualTo("ArgoCD");
        assertThat(images.get(1).workflowRunUrl()).isNull();
    }

    @Test
    void fallsBackToTheRunningPodWhenNoRevisionHistoryExistsYet() {
        when(kubernetes.imageHistory(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of());

        List<ContainerImageEntryDto> images = service.images(
                repo, EnvironmentName.DEV, live(REPOSITORY + ":2.14.3", "sha256:running"));

        assertThat(images).hasSize(1);
        assertThat(images.getFirst().tag()).isEqualTo("2.14.3");
        assertThat(images.getFirst().currentlyRunning()).isTrue();
        assertThat(images.getFirst().digest()).isEqualTo("sha256:running");
    }

    @Test
    void reportsNoImagesWhenNothingIsDeployed() {
        when(kubernetes.imageHistory(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of());

        List<ContainerImageEntryDto> images = service.images(
                repo, EnvironmentName.DEV,
                new KubernetesEksService.LiveWorkload("dev-ns", "eks-dev-sandbox", null, null, 0, 0, null, false));

        assertThat(images).isEmpty();
        assertThat(service.latestRunning(images, live(null))).isNull();
    }

    @Test
    void picksTheRunningEntryAndFallsBackToTheNewest() {
        ContainerImageEntryDto newest = image("2.15.0", false);
        ContainerImageEntryDto running = image("2.14.3", true);
        List<ContainerImageEntryDto> images = List.of(newest, running);

        assertThat(service.latestRunning(images, live(REPOSITORY + ":2.14.3"))).isSameAs(running);
        assertThat(service.latestRunning(images, live(REPOSITORY + ":9.9.9"))).isSameAs(newest);
        assertThat(ImageHistoryService.containsTag(images, "2.15.0")).isTrue();
        assertThat(ImageHistoryService.containsTag(images, "9.9.9")).isFalse();
    }

    private static KubernetesEksService.ImageRevision revision(String image, String tag, String digest,
                                                              long revision, String changeCause) {
        return new KubernetesEksService.ImageRevision(
                image, tag, digest, revision,
                Instant.parse("2026-12-01T10:00:00Z").plusSeconds(revision * 3600),
                changeCause, 2);
    }

    private static KubernetesEksService.LiveWorkload live(String runningImage) {
        return live(runningImage, "sha256:running");
    }

    private static KubernetesEksService.LiveWorkload live(String runningImage, String digest) {
        return new KubernetesEksService.LiveWorkload(
                "dev-ns", "eks-dev-sandbox", runningImage, digest, 2, 2, "payments-api-6f8c9", runningImage != null);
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
        repository.setHelmValuesPathPattern("helm/values-{env}.yaml");
        repository.setImageRepository(REPOSITORY);
        repository.setArgoAppPrefix("payments-api");
        return repository;
    }
}
