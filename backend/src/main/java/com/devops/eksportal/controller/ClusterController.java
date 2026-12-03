package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.EksClusterDto;
import com.devops.eksportal.service.EksClusterService;
import com.devops.eksportal.service.PortalDemoService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Exposes the EKS control planes the portal targets, read through the AWS EKS API
 * (IRSA credentials). Useful for confirming the environment → cluster mapping.
 */
@RestController
@RequestMapping("/api/eks")
public class ClusterController {

    private final EksClusterService eksClusterService;
    private final PortalDemoService demo;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    public ClusterController(EksClusterService eksClusterService, PortalDemoService demo) {
        this.eksClusterService = eksClusterService;
        this.demo = demo;
    }

    @GetMapping("/clusters")
    public List<EksClusterDto> clusters() {
        if (mockMode) {
            return demo.demoClusters();
        }
        return eksClusterService.clusters().stream()
                .map(cluster -> new EksClusterDto(cluster.name(), cluster.version(), cluster.status(),
                        cluster.endpoint(), cluster.arn(), cluster.platformVersion()))
                .toList();
    }
}
