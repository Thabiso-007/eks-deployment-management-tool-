package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.EksClusterDto;
import com.devops.eksportal.service.EksClusterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Clusters")
public class ClusterController {

    private final EksClusterService eksClusterService;

    public ClusterController(EksClusterService eksClusterService) {
        this.eksClusterService = eksClusterService;
    }

    @Operation(summary = "List EKS clusters", description = "Kubernetes version, status, endpoint and owning AWS account, read per account from the AWS EKS API.")
    @GetMapping("/clusters")
    public List<EksClusterDto> clusters() {
        return eksClusterService.clusters().stream()
                .map(cluster -> new EksClusterDto(cluster.name(), cluster.version(), cluster.status(),
                        cluster.endpoint(), cluster.arn(), cluster.platformVersion(),
                        cluster.awsAccountId(), cluster.awsAccountLabel()))
                .toList();
    }
}
