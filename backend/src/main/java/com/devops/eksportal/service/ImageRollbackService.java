package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.ContainerImageEntryDto;
import com.devops.eksportal.dto.PortalDtos.ImageRollbackRequest;
import com.devops.eksportal.dto.PortalDtos.RollbackResultDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Rollback = re-point the Helm values image tag to a previously published GHCR build and let
 * ArgoCD reconcile it. No kubectl, no manual helm upgrade: everything stays GitOps auditable.
 */
@Service
public class ImageRollbackService {

    private static final Logger log = LoggerFactory.getLogger(ImageRollbackService.class);

    private final HelmValuesGitOpsService gitOps;
    private final GhcrImageService ghcrImageService;
    private final KubernetesEksService kubernetesService;
    private final ArgoCdService argoCdService;
    private final AuditLog audit;

    public ImageRollbackService(HelmValuesGitOpsService gitOps,
                                GhcrImageService ghcrImageService,
                                KubernetesEksService kubernetesService,
                                ArgoCdService argoCdService,
                                AuditLog audit) {
        this.gitOps = gitOps;
        this.ghcrImageService = ghcrImageService;
        this.kubernetesService = kubernetesService;
        this.argoCdService = argoCdService;
        this.audit = audit;
    }

    public RollbackResultDto rollback(ImageRollbackRequest request) {
        RegisteredRepository repo = gitOps.requireService(request.serviceName());
        EnvironmentName environment = EnvironmentName.fromSlug(request.environment());

        String owner = gitOps.owner(repo);
        String packageName = repo.getGhcrImageName().contains("/")
                ? repo.getGhcrImageName().substring(repo.getGhcrImageName().lastIndexOf('/') + 1)
                : repo.getGhcrImageName();

        KubernetesEksService.LiveWorkload live = kubernetesService.describeWorkload(
                environment.getEksCluster(), environment.getDefaultNamespace(), repo.getServiceName());

        List<ContainerImageEntryDto> registryImages =
                ghcrImageService.recentImages(owner, packageName, live.runningImage());

        boolean tagExists = registryImages.stream()
                .anyMatch(img -> img.tag().equals(request.targetImageTag()));
        if (!tagExists) {
            throw new IllegalArgumentException(
                    "Image tag '" + request.targetImageTag() + "' is not published in GHCR for "
                            + packageName + ". Pick one of the last 5 builds.");
        }

        String previousTag = Optional.ofNullable(live.runningImage())
                .map(img -> img.contains(":") ? img.substring(img.lastIndexOf(':') + 1) : img)
                .orElse("unknown");

        String commitSha = gitOps.setImageTag(repo, environment, request.targetImageTag(),
                request.reason() != null ? request.reason() : "image rollback");

        String syncStatus = "COMMIT_PUSHED";
        if (request.triggerArgoSync()) {
            syncStatus = argoCdService.sync(gitOps.argoAppName(repo, environment));
        }

        log.warn("Rollback service={} env={} {} -> {} commit={} argo={}",
                repo.getServiceName(), environment.getSlug(), previousTag,
                request.targetImageTag(), commitSha, syncStatus);
        audit.rollback(repo.getServiceName(), environment.getSlug(), previousTag,
                request.targetImageTag(), commitSha, request.reason());

        return new RollbackResultDto(
                repo.getServiceName(),
                environment.getSlug(),
                previousTag,
                request.targetImageTag(),
                commitSha,
                gitOps.resolveValuesPath(repo.getHelmValuesPathPattern(), environment),
                syncStatus,
                Instant.now()
        );
    }
}
