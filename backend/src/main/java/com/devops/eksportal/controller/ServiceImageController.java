package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.*;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import com.devops.eksportal.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/services")
@Tag(name = "Services")
public class ServiceImageController {

    private final RegisteredRepositoryDao repositoryDao;
    private final PortalDemoService demo;
    private final GhcrImageService ghcrImageService;
    private final KubernetesEksService kubernetesService;
    private final ImageRollbackService rollbackService;
    private final HelmValuesGitOpsService gitOps;
    private final ArgoCdService argoCdService;
    private final ActuatorHealthService actuatorHealthService;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    public ServiceImageController(RegisteredRepositoryDao repositoryDao,
                                  PortalDemoService demo,
                                  GhcrImageService ghcrImageService,
                                  KubernetesEksService kubernetesService,
                                  ImageRollbackService rollbackService,
                                  HelmValuesGitOpsService gitOps,
                                  ArgoCdService argoCdService,
                                  ActuatorHealthService actuatorHealthService) {
        this.repositoryDao = repositoryDao;
        this.demo = demo;
        this.ghcrImageService = ghcrImageService;
        this.kubernetesService = kubernetesService;
        this.rollbackService = rollbackService;
        this.gitOps = gitOps;
        this.argoCdService = argoCdService;
        this.actuatorHealthService = actuatorHealthService;
    }

    @Operation(summary = "Service dashboards",
        description = "Latest running image (live EKS), the five most recent GHCR builds, replicas and ArgoCD state per service.")
    @GetMapping
    public List<ServiceImageDashboardDto> services(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        if (mockMode) {
            return demo.dashboards(env);
        }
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
        return mockMode ? demo.dashboard(repo, env) : liveDashboard(repo, env);
    }

    @Operation(summary = "Last five images", description = "GHCR package versions capped at five, matched with the running image.")
    @GetMapping("/{serviceName}/images")
    public List<ContainerImageEntryDto> images(@PathVariable String serviceName,
                                               @RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        RegisteredRepository repo = gitOps.requireService(serviceName);
        if (mockMode) {
            return demo.imagesFor(serviceName, env.getSlug());
        }
        KubernetesEksService.LiveWorkload live = kubernetesService.describeWorkload(
                env.getEksCluster(), env.getDefaultNamespace(), serviceName);
        String packageName = repo.getGhcrImageName().contains("/")
                ? repo.getGhcrImageName().substring(repo.getGhcrImageName().lastIndexOf('/') + 1)
                : repo.getGhcrImageName();
        return ghcrImageService.recentImages(gitOps.owner(repo), packageName, live.runningImage());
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
        if (mockMode) {
            return demo.demoHealth(repo, env, healthPath);
        }
        return actuatorHealthService.probe(repo, env, healthPath);
    }

    @Operation(summary = "Roll back an image",
        description = "Rewrites image.tag in the environment values file, commits to GitHub and optionally triggers an ArgoCD sync.")
    @PostMapping("/rollback")
    public RollbackResultDto rollback(@Valid @RequestBody ImageRollbackRequest request) {
        EnvironmentName env = EnvironmentName.fromSlug(request.environment());
        RegisteredRepository repo = gitOps.requireService(request.serviceName());
        if (mockMode) {
            return demo.rollback(repo, env, request.targetImageTag(), request.reason());
        }
        return rollbackService.rollback(request);
    }

    private ServiceImageDashboardDto liveDashboard(RegisteredRepository repo, EnvironmentName env) {
        KubernetesEksService.LiveWorkload live = kubernetesService.describeWorkload(
                env.getEksCluster(), env.getDefaultNamespace(), repo.getServiceName());

        String packageName = repo.getGhcrImageName().contains("/")
                ? repo.getGhcrImageName().substring(repo.getGhcrImageName().lastIndexOf('/') + 1)
                : repo.getGhcrImageName();

        List<ContainerImageEntryDto> recent = ghcrImageService.recentImages(
                gitOps.owner(repo), packageName, live.runningImage());

        String runningTag = live.runningImage() != null && live.runningImage().contains(":")
                ? live.runningImage().substring(live.runningImage().lastIndexOf(':') + 1)
                : null;

        ContainerImageEntryDto latest = recent.stream()
                .filter(img -> runningTag != null && runningTag.equals(img.tag()))
                .findFirst()
                .orElse(recent.isEmpty() ? null : recent.getFirst());

        ArgoCdService.ArgoStatus argo = argoCdService.status(gitOps.argoAppName(repo, env));

        return new ServiceImageDashboardDto(
                repo.getServiceName(),
                repo.getArchitectureType().name(),
                env.getSlug(),
                env.isMockEnvironment(),
                live.found(),
                live.found()
                        ? "Running " + runningTag + " in " + env.getDefaultNamespace()
                        : "No image running in this environment yet.",
                latest,
                recent.stream().limit(5).toList(),
                live.desiredReplicas(),
                live.readyReplicas(),
                argo.syncStatus(),
                argo.healthStatus()
        );
    }
}
