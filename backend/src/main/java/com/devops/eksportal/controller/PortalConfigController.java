package com.devops.eksportal.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/portal")
public class PortalConfigController {

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    @Value("${devops.aws.region:af-south-1}")
    private String region;

    @Value("${devops.eks.default-cluster:eks-enterprise-cluster}")
    private String defaultCluster;

    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of(
                "mockMode", mockMode,
                "awsRegion", region,
                "defaultCluster", defaultCluster,
                "application", "EKS Deployment Management Portal",
                "version", "1.0.0"
        );
    }
}
