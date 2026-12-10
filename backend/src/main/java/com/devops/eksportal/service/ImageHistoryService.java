package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.ContainerImageEntryDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the "five most recent images" view from what the EKS cluster has actually run, instead of
 * asking a container registry.
 *
 * <p>Images live in JFrog behind an admin account whose password is rotated every day, so the portal
 * never holds those credentials. Every ArgoCD/Helm rollout leaves a ReplicaSet behind in the target
 * namespace, and that ReplicaSet remembers its image, revision number and creation time — which is
 * exactly the history a developer needs for "what is running" and "roll back to what previously
 * ran".</p>
 */
@Slf4j
@Service
public class ImageHistoryService {

    /** The UI shows five slots; the API never returns more. */
    public static final int MAX_IMAGES = 5;

    private static final String DEPLOYED_BY_ARGO = "ArgoCD";

    private static final Pattern COMMIT_IN_TAG = Pattern.compile("([0-9a-f]{7,40})$");

    private final KubernetesEksService kubernetesService;

    public ImageHistoryService(KubernetesEksService kubernetesService) {
        this.kubernetesService = kubernetesService;
    }

    public List<ContainerImageEntryDto> images(RegisteredRepository repo, EnvironmentName environment) {
        return images(repo, environment, kubernetesService.describeWorkload(
                environment.getEksCluster(), environment.getDefaultNamespace(), repo.getServiceName()));
    }

    public List<ContainerImageEntryDto> images(RegisteredRepository repo, EnvironmentName environment,
                                              KubernetesEksService.LiveWorkload live) {
        List<KubernetesEksService.ImageRevision> revisions = kubernetesService.imageHistory(
                environment.getEksCluster(), environment.getDefaultNamespace(), repo.getServiceName(), MAX_IMAGES);

        List<ContainerImageEntryDto> entries = new ArrayList<>();
        for (KubernetesEksService.ImageRevision revision : revisions) {
            entries.add(toDto(revision, live.runningImage()));
        }

        // No ReplicaSet history yet (first deploy still rolling, or history pruned): show what runs.
        if (entries.isEmpty() && live.found() && live.runningImage() != null) {
            entries.add(new ContainerImageEntryDto(
                    tagOf(live.runningImage()),
                    live.imageDigest(),
                    live.runningImage(),
                    Instant.now(),
                    commitFromTag(tagOf(live.runningImage())),
                    DEPLOYED_BY_ARGO,
                    null,
                    true
            ));
        }
        List<ContainerImageEntryDto> limited = entries.stream().limit(MAX_IMAGES).toList();
        log.debug("Image history service={} env={} cluster={} namespace={} revisions={} running={} shown={}",
                repo.getServiceName(), environment.getSlug(), environment.getEksCluster(),
                environment.getDefaultNamespace(), revisions.size(), live.runningImage(), limited.size());
        if (limited.isEmpty()) {
            log.info("No image running and no revision history service={} env={} cluster={} namespace={}",
                    repo.getServiceName(), environment.getSlug(), environment.getEksCluster(),
                    environment.getDefaultNamespace());
        }
        return limited;
    }

    /**
     * The image the environment is running, matched by tag against the history. Falls back to the
     * newest history entry so the overview never claims "running" for an image that is not.
     */
    public ContainerImageEntryDto latestRunning(List<ContainerImageEntryDto> images,
                                                KubernetesEksService.LiveWorkload live) {
        String runningTag = live.runningImage() != null ? tagOf(live.runningImage()) : null;
        if (runningTag != null) {
            for (ContainerImageEntryDto image : images) {
                if (runningTag.equals(image.tag())) {
                    return image;
                }
            }
        }
        return images.isEmpty() ? null : images.getFirst();
    }

    /** Pure predicate over the EKS-derived history; no state, so the rollback guard cannot drift. */
    public static boolean containsTag(List<ContainerImageEntryDto> images, String tag) {
        return images.stream().anyMatch(image -> image.tag().equals(tag));
    }

    private ContainerImageEntryDto toDto(KubernetesEksService.ImageRevision revision, String runningImage) {
        return new ContainerImageEntryDto(
                revision.tag(),
                revision.digest(),
                revision.image(),
                revision.deployedAt(),
                commitFromTag(revision.tag()),
                revision.changeCause() != null && !revision.changeCause().isBlank()
                        ? revision.changeCause() : DEPLOYED_BY_ARGO,
                null,
                revision.image().equals(runningImage)
        );
    }

    public static String tagOf(String image) {
        if (image == null || image.isBlank()) {
            return "latest";
        }
        int colon = image.lastIndexOf(':');
        int slash = image.lastIndexOf('/');
        return colon > slash ? image.substring(colon + 1) : "latest";
    }

    /**
     * Images are tagged with the build (often the commit), e.g. {@code 2.14.3}, {@code 2.14.3-a1b2c3d}
     * or {@code sha-a1b2c3d}; the suffix is surfaced as provenance without contacting a registry.
     */
    static String commitFromTag(String tag) {
        if (tag == null) {
            return null;
        }
        Matcher matcher = COMMIT_IN_TAG.matcher(tag.toLowerCase());
        return matcher.find() ? matcher.group(1) : null;
    }
}
