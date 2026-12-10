package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.EnvironmentDto;
import com.devops.eksportal.model.EnvironmentName;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/environments")
@Tag(name = "Environments")
public class EnvironmentController {

    @Operation(summary = "List environments",
        description = "dev, dev-1, dev-2, dev-3 (mock: where developers mock deployments) plus sit, uat, hotfix and prod, with their EKS cluster and namespace.")
    @GetMapping
    public List<EnvironmentDto> environments() {
        return Arrays.stream(EnvironmentName.values())
                .map(env -> new EnvironmentDto(
                        env.getSlug(),
                        env.getSlug().toUpperCase(),
                        env.isMockEnvironment(),
                        env.getEksCluster(),
                        env.getDefaultNamespace(),
                        env.isMockEnvironment() ? "mock" : "promotion"
                ))
                .toList();
    }
}
