package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.EnvironmentDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.service.AwsAccountCatalog;
import com.devops.eksportal.service.AwsAccountCatalog.AwsTarget;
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

    private final AwsAccountCatalog awsAccounts;

    public EnvironmentController(AwsAccountCatalog awsAccounts) {
        this.awsAccounts = awsAccounts;
    }

    @Operation(summary = "List environments",
        description = "dev, dev-1, dev-2, dev-3 (mock: where developers mock deployments) plus sit, uat, hotfix and prod, "
                + "with their EKS cluster, namespace and AWS account (non-production vs production).")
    @GetMapping
    public List<EnvironmentDto> environments() {
        return Arrays.stream(EnvironmentName.values())
                .map(env -> {
                    AwsTarget target = awsAccounts.targetFor(env);
                    return new EnvironmentDto(
                            env.getSlug(),
                            env.getSlug().toUpperCase(),
                            env.isMockEnvironment(),
                            env.getEksCluster(),
                            env.getDefaultNamespace(),
                            env.isMockEnvironment() ? "mock" : "promotion",
                            target.accountId(),
                            target.label(),
                            target.region()
                    );
                })
                .toList();
    }
}
