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
 * Rollback = re-point the Helm values image tag to one of the images this environment has already
 * run (read from the deployment's ReplicaSet revisions in EKS) and let ArgoCD reconcile it. No
 * kubectl, no manual helm upgrade, and no registry credentials: everything stays GitOps auditable.
 */
@Service
public class ImageRollbackService {

    private static final Logger log = LoggerFactory.getLogger(ImageRollbackService.class);

    private final HelmValuesGitOpsService gitOps;
    private final ImageHistoryService imageHistoryService;
    private final KubernetesEksService kubernetesService;
    private final ArgoCdService argoCdService;
    private final AuditLog audit;

    public ImageRollbackService(HelmValuesGitOpsService gitOps,
                                ImageHistoryService imageHistoryService,
                                KubernetesEksService kubernetesService,
                                ArgoCdService argoCdService,
                                AuditLog audit) {
        this.gitOps = gitOps;
        this.imageHistoryService = imageHistoryService;
        this.kubernetesService = kubernetesService;
        this.argoCdService = argoCdService;
        this.audit = audit;
    }

    public RollbackResultDto rollback(ImageRollbackRequest request) {
        RegisteredRepository repo = gitOps.requireService(request.serviceName());
        EnvironmentName environment = EnvironmentName.fromSlug(request.environment());

        KubernetesEksService.LiveWorkload live = kubernetesService.describeWorkload(
                environment.getEksCluster(), environment.getDefaultNamespace(), repo.getServiceName());

        List<ContainerImageEntryDto> clusterImages = imageHistoryService.images(repo, environment, live);
        if (clusterImages.isEmpty()) {
            throw new IllegalArgumentException("EKS reports no deployment history for '" + repo.getServiceName()
                    + "' in " + environment.getSlug() + " — deploy it once before rolling back.");
        }
        if (!imageHistoryService.containsTag(clusterImages, request.targetImageTag())) {
            throw new IllegalArgumentException(
                    "Image tag '" + request.targetImageTag() + "' never ran in " + environment.getSlug()
                            + ". Pick one of the " + clusterImages.size() + " images EKS reports for this environment.");
        }

        String previousTag = Optional.ofNullable(live.runningImage())
                .map(ImageHistoryService::tagOf)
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
