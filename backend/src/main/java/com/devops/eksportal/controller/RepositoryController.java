package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.HelmValuesInspectDto;
import com.devops.eksportal.dto.PortalDtos.RegisterRepoRequest;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.model.ServiceArchitectureType;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import com.devops.eksportal.service.AuditLog;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.PortalDemoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * Repo registration: microservices, Angular frontends and legacy monoliths can all be
 * onboarded with a GitHub URL plus a per-environment Helm values path pattern.
 */
@RestController
@RequestMapping("/api/repositories")
@Tag(name = "Repositories")
public class RepositoryController {

    private static final Logger log = LoggerFactory.getLogger(RepositoryController.class);

    private final RegisteredRepositoryDao repositoryDao;
    private final HelmValuesGitOpsService gitOps;
    private final PortalDemoService demo;
    private final AuditLog audit;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    public RepositoryController(RegisteredRepositoryDao repositoryDao,
                                HelmValuesGitOpsService gitOps,
                                PortalDemoService demo,
                                AuditLog audit) {
        this.repositoryDao = repositoryDao;
        this.gitOps = gitOps;
        this.demo = demo;
        this.audit = audit;
    }

    @Operation(summary = "List registered repositories", description = "Microservices, Angular frontends and monoliths tracked by the portal.")
    @GetMapping
    public List<RegisteredRepository> list() {
        return repositoryDao.findAll().stream()
                .sorted((a, b) -> a.getServiceName().compareToIgnoreCase(b.getServiceName()))
                .toList();
    }

    @Operation(summary = "Inspect a Helm values file",
        description = "Resolves the values pattern for the environment and returns the raw YAML plus parsed image/ingress fields.")
    @GetMapping("/{serviceName}/helm-values")
    public HelmValuesInspectDto helmValues(@PathVariable String serviceName,
                                           @RequestParam String environment) {
        RegisteredRepository repo = gitOps.requireService(serviceName);
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        return mockMode ? demo.helmValues(repo, env) : gitOps.inspect(serviceName, env);
    }

    @Operation(summary = "Register a repository",
        description = "Onboards a service or monolith with its GitHub URL, GHCR image and values-{env}.yaml path pattern.")
    @PostMapping
    public ResponseEntity<RegisteredRepository> register(@Valid @RequestBody RegisterRepoRequest request) {
        if (repositoryDao.findByServiceName(request.serviceName()).isPresent()) {
            throw new IllegalArgumentException("Service '" + request.serviceName() + "' is already registered.");
        }

        RegisteredRepository repo = new RegisteredRepository();
        repo.setServiceName(request.serviceName().trim());
        repo.setArchitectureType(ServiceArchitectureType.valueOf(request.architectureType().toUpperCase()));
        repo.setGithubRepoUrl(request.githubRepoUrl().trim());
        repo.setDefaultBranch(request.defaultBranch() != null && !request.defaultBranch().isBlank()
                ? request.defaultBranch() : "main");
        repo.setHelmValuesPathPattern(request.helmValuesPathPattern());
        repo.setGhcrImageName(request.ghcrImageName());
        repo.setArgoAppPrefix(request.serviceName().trim());
        repo.setTeamOwner(request.teamOwner());
        repo.setServicePort(request.servicePort() != null ? request.servicePort() : 8080);
        repo.setHealthCheckPath(request.healthCheckPath() != null && !request.healthCheckPath().isBlank()
                ? request.healthCheckPath() : "/actuator/health");
        repo.setRegisteredAt(Instant.now());

        RegisteredRepository saved = repositoryDao.save(repo);
        log.info("Repository registered service={} type={} repo={} pattern={} port={} healthPath={}",
                saved.getServiceName(), saved.getArchitectureType(), saved.getGithubRepoUrl(),
                saved.getHelmValuesPathPattern(), saved.getServicePort(), saved.getHealthCheckPath());
        audit.repositoryRegistered(saved.getServiceName(), saved.getArchitectureType().name(),
                saved.getGithubRepoUrl(), saved.getHelmValuesPathPattern());

        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @Operation(summary = "Remove a repository", description = "Stops tracking the service; no cluster resources are touched.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        String serviceName = repositoryDao.findById(id)
                .map(RegisteredRepository::getServiceName)
                .orElse(id);
        repositoryDao.deleteById(id);
        log.info("Repository removed id={} service={}", id, serviceName);
        audit.repositoryRemoved(serviceName, "portal-user");
        return ResponseEntity.noContent().build();
    }
}
