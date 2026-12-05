package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.*;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import com.devops.eksportal.service.ActuatorHealthService;
import com.devops.eksportal.service.ArgoCdService;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.ImageHistoryService;
import com.devops.eksportal.service.ImageRollbackService;
import com.devops.eksportal.service.KubernetesEksService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/services")
@Tag(name = "Services")
public class ServiceImageController {

    private final RegisteredRepositoryDao repositoryDao;
    private final ImageHistoryService imageHistoryService;
    private final KubernetesEksService kubernetesService;
    private final ImageRollbackService rollbackService;
    private final HelmValuesGitOpsService gitOps;
    private final ArgoCdService argoCdService;
    private final ActuatorHealthService actuatorHealthService;

    public ServiceImageController(RegisteredRepositoryDao repositoryDao,
                                  ImageHistoryService imageHistoryService,
                                  KubernetesEksService kubernetesService,
                                  ImageRollbackService rollbackService,
                                  HelmValuesGitOpsService gitOps,
                                  ArgoCdService argoCdService,
                                  ActuatorHealthService actuatorHealthService) {
        this.repositoryDao = repositoryDao;
        this.imageHistoryService = imageHistoryService;
        this.kubernetesService = kubernetesService;
        this.rollbackService = rollbackService;
        this.gitOps = gitOps;
        this.argoCdService = argoCdService;
        this.actuatorHealthService = actuatorHealthService;
    }

    @Operation(summary = "Service dashboards",
        description = "Latest running image and the five most recent rollouts, all read from EKS, plus replicas and ArgoCD state per service.")
    @GetMapping
    public List<ServiceImageDashboardDto> services(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        List<ServiceImageDashboardDto> result = new ArrayList<>();
        for (RegisteredRepository repo : repositoryDao.findAll()) {
            result.add(liveDashboard(repo, env));
        }
        return result;
    }

    @Operation(summary = "Single service dashboard")
    @GetMapping("/{serviceName}")
    public ServiceImageDashboardDto service(@PathVariable String serviceName,
                                            @RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        RegisteredRepository repo = gitOps.requireService(serviceName);
        return liveDashboard(repo, env);
    }

    @Operation(summary = "Last five images",
        description = "Five most recent images this environment has run, reconstructed from deployment revisions in EKS (no registry credentials required).")
    @GetMapping("/{serviceName}/images")
    public List<ContainerImageEntryDto> images(@PathVariable String serviceName,
                                               @RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        RegisteredRepository repo = gitOps.requireService(serviceName);
        return imageHistoryService.images(repo, env);
    }

    /**
     * Runs the Actuator health probe used by the ALB target group for this service's ingress.
     */
    @Operation(summary = "Actuator health probe",
        description = "Probes the Spring Boot Actuator endpoint used as the ALB target-group health check and reports the ALB verdict.")
    @GetMapping("/{serviceName}/health")
    public ActuatorHealthDto health(@PathVariable String serviceName,
                                    @RequestParam(defaultValue = "dev") String environment,
                                    @RequestParam(required = false) String healthPath) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        RegisteredRepository repo = gitOps.requireService(serviceName);
        return actuatorHealthService.probe(repo, env, healthPath);
    }

    @Operation(summary = "Roll back an image",
        description = "Rewrites image.tag in the environment values file, commits to GitHub and optionally triggers an ArgoCD sync.")
    @PostMapping("/rollback")
    public RollbackResultDto rollback(@Valid @RequestBody ImageRollbackRequest request) {
        EnvironmentName env = EnvironmentName.fromSlug(request.environment());
        RegisteredRepository repo = gitOps.requireService(request.serviceName());
        return rollbackService.rollback(request);
    }

    private ServiceImageDashboardDto liveDashboard(RegisteredRepository repo, EnvironmentName env) {
        KubernetesEksService.LiveWorkload live = kubernetesService.describeWorkload(
                env.getEksCluster(), env.getDefaultNamespace(), repo.getServiceName());

        List<ContainerImageEntryDto> recent = imageHistoryService.images(repo, env, live);
        ContainerImageEntryDto latest = imageHistoryService.latestRunning(recent, live);
        String runningTag = live.runningImage() != null ? ImageHistoryService.tagOf(live.runningImage()) : null;

        ArgoCdService.ArgoStatus argo = argoCdService.status(gitOps.argoAppName(repo, env));

        return new ServiceImageDashboardDto(
                repo.getServiceName(),
                repo.getArchitectureType().name(),
                env.getSlug(),
                env.isSandboxEnvironment(),
                live.found(),
                live.found() && runningTag != null
                        ? "Running " + runningTag + " in " + env.getDefaultNamespace()
                        : "No image running in this environment yet.",
                latest,
                recent,
                live.desiredReplicas(),
                live.readyReplicas(),
                argo.syncStatus(),
                argo.healthStatus()
        );
    }
}
