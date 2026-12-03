package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.AlbIngressConfigRequest;
import com.devops.eksportal.dto.PortalDtos.AlbIngressStateDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.service.AuditLog;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.KubernetesEksService;
import com.devops.eksportal.service.PortalDemoService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AWS ALB Ingress management. Every change is written into the environment's Helm values
 * file, committed to GitHub, and optionally synced by ArgoCD.
 */
@RestController
@RequestMapping("/api/ingress")
public class IngressController {

    private final PortalDemoService demo;
    private final HelmValuesGitOpsService gitOps;
    private final KubernetesEksService kubernetesService;
    private final AuditLog audit;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    public IngressController(PortalDemoService demo, HelmValuesGitOpsService gitOps,
                             KubernetesEksService kubernetesService,
                             AuditLog audit) {
        this.demo = demo;
        this.gitOps = gitOps;
        this.kubernetesService = kubernetesService;
        this.audit = audit;
    }

    @GetMapping
    public List<AlbIngressStateDto> list(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        if (mockMode) {
            return demo.ingressesFor(env.getSlug());
        }
        return kubernetesService.listAlbIngresses(env.getEksCluster(), env.getDefaultNamespace(), env.getSlug());
    }

    @GetMapping("/{serviceName}")
    public ResponseEntity<AlbIngressStateDto> get(@PathVariable String serviceName,
                                                  @RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        gitOps.requireService(serviceName);
        if (mockMode) {
            return demo.ingressFor(serviceName, env.getSlug())
                    .map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.noContent().build());
        }
        return kubernetesService.listAlbIngresses(env.getEksCluster(), env.getDefaultNamespace(), env.getSlug())
                .stream()
                .filter(state -> state.serviceName().equals(serviceName))
                .findFirst()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/{serviceName}")
    public AlbIngressStateDto upsert(@PathVariable String serviceName,
                                     @Valid @RequestBody AlbIngressConfigRequest request) {
        EnvironmentName env = EnvironmentName.fromSlug(request.environment());
        RegisteredRepository repo = gitOps.requireService(serviceName);
        if (mockMode) {
            return demo.upsertIngress(repo, env, request);
        }
        return gitOps.applyIngress(repo, env, request);
    }

    @DeleteMapping("/{serviceName}")
    public ResponseEntity<Void> delete(@PathVariable String serviceName,
                                       @RequestParam String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        gitOps.requireService(serviceName);
        if (mockMode) {
            demo.deleteIngress(serviceName, env.getSlug());
        }
        audit.ingressDeleted(serviceName, env.getSlug());
        return ResponseEntity.noContent().build();
    }
}
