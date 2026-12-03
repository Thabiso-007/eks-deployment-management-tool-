package com.devops.eksportal.controller;

import com.devops.eksportal.config.KubernetesClientProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Portal runtime configuration, including how the backend reaches Kubernetes: the pod service
 * account (IRSA) in the cluster, or a kubeconfig file when running locally.
 */
@RestController
@RequestMapping("/api/portal")
@Tag(name = "Portal")
public class PortalConfigController {

    private final KubernetesClientProvider kubernetesClients;

    @Value("${devops.aws.region:af-south-1}")
    private String region;

    @Value("${devops.eks.default-cluster:eks-enterprise-cluster}")
    private String defaultCluster;

    public PortalConfigController(KubernetesClientProvider kubernetesClients) {
        this.kubernetesClients = kubernetesClients;
    }

    @Operation(summary = "Portal configuration",
        description = "AWS region, default cluster and Kubernetes access mode (in-cluster service account or kubeconfig).")
    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> clusterAccess = new LinkedHashMap<>();
        clusterAccess.put("mode", kubernetesClients.mode());
        clusterAccess.put("kubeconfigPath", kubernetesClients.kubeconfigPath());
        clusterAccess.put("pinnedContext", kubernetesClients.pinnedContext());
        clusterAccess.put("contexts", kubernetesClients.contexts());

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("awsRegion", region);
        config.put("defaultCluster", defaultCluster);
        config.put("application", "EKS Deployment Management Portal");
        config.put("version", "1.0.0");
        config.put("clusterAccess", clusterAccess);
        return config;
    }
}
