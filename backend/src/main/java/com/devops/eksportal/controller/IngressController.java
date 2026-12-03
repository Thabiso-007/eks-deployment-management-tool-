package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.AlbIngressConfigRequest;
import com.devops.eksportal.dto.PortalDtos.AlbIngressStateDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.service.AuditLog;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.KubernetesEksService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AWS ALB Ingress management. Every change is written into the environment's Helm values
 * file, committed to GitHub, and optionally synced by ArgoCD.
 */
@RestController
@RequestMapping("/api/ingress")
@Tag(name = "Ingress")
public class IngressController {

    private final HelmValuesGitOpsService gitOps;
    private final KubernetesEksService kubernetesService;
    private final AuditLog audit;

    public IngressController(HelmValuesGitOpsService gitOps,
                             KubernetesEksService kubernetesService,
                             AuditLog audit) {
        this.gitOps = gitOps;
        this.kubernetesService = kubernetesService;
        this.audit = audit;
    }

    @Operation(summary = "List ALB ingresses", description = "Read from the EKS cluster so drift from Helm is visible.")
    @GetMapping
    public List<AlbIngressStateDto> list(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        return kubernetesService.listAlbIngresses(env.getEksCluster(), env.getDefaultNamespace(), env.getSlug());
    }

    @Operation(summary = "Get a service ingress")
    @GetMapping("/{serviceName}")
    public ResponseEntity<AlbIngressStateDto> get(@PathVariable String serviceName,
                                                  @RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        gitOps.requireService(serviceName);
        return kubernetesService.listAlbIngresses(env.getEksCluster(), env.getDefaultNamespace(), env.getSlug())
                .stream()
                .filter(state -> state.serviceName().equals(serviceName))
                .findFirst()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Operation(summary = "Create or update an ALB ingress",
        description = "Writes ALB annotations (including the actuator health check), host/path rules and the TLS block into Helm values.")
    @PutMapping("/{serviceName}")
    public AlbIngressStateDto upsert(@PathVariable String serviceName,
                                     @Valid @RequestBody AlbIngressConfigRequest request) {
        EnvironmentName env = EnvironmentName.fromSlug(request.environment());
        RegisteredRepository repo = gitOps.requireService(serviceName);
        return gitOps.applyIngress(repo, env, request);
    }

    @Operation(summary = "Remove an ingress",
        description = "Sets ingress.enabled=false in the environment values file and commits it; ArgoCD removes the ALB rule.")
    @DeleteMapping("/{serviceName}")
    public ResponseEntity<Void> delete(@PathVariable String serviceName,
                                       @RequestParam String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        RegisteredRepository repo = gitOps.requireService(serviceName);
        gitOps.disableIngress(repo, env);
        audit.ingressDeleted(serviceName, env.getSlug());
        return ResponseEntity.noContent().build();
    }
}
