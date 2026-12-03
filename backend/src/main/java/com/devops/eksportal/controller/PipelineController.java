package com.devops.eksportal.controller;

import com.devops.eksportal.dto.PortalDtos.PipelineStatusDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import com.devops.eksportal.service.ArgoCdService;
import com.devops.eksportal.service.GitHubActionsService;
import com.devops.eksportal.service.HelmValuesGitOpsService;
import com.devops.eksportal.service.PortalDemoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * GitHub Actions + ArgoCD delivery view: which commit built the image, which Argo application
 * owns the environment and whether the cluster is Synced / Healthy.
 */
@RestController
@RequestMapping("/api/pipelines")
@Tag(name = "Delivery")
public class PipelineController {

    private final PortalDemoService demo;
    private final RegisteredRepositoryDao repositoryDao;
    private final GitHubActionsService gitHubActionsService;
    private final ArgoCdService argoCdService;
    private final HelmValuesGitOpsService gitOps;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    public PipelineController(PortalDemoService demo,
                              RegisteredRepositoryDao repositoryDao,
                              GitHubActionsService gitHubActionsService,
                              ArgoCdService argoCdService,
                              HelmValuesGitOpsService gitOps) {
        this.demo = demo;
        this.repositoryDao = repositoryDao;
        this.gitHubActionsService = gitHubActionsService;
        this.argoCdService = argoCdService;
        this.gitOps = gitOps;
    }

    @Operation(summary = "Delivery board", description = "Latest GitHub Actions run per service plus its ArgoCD application sync and health.")
    @GetMapping
    public List<PipelineStatusDto> pipelines(@RequestParam(defaultValue = "dev") String environment) {
        EnvironmentName env = EnvironmentName.fromSlug(environment);
        if (mockMode) {
            return demo.pipelines(env.getSlug());
        }

        List<PipelineStatusDto> result = new ArrayList<>();
        for (RegisteredRepository repo : repositoryDao.findAll()) {
            GitHubActionsService.LatestRun run = gitHubActionsService.latestRun(
                    gitOps.owner(repo), gitOps.repositoryName(repo), repo.getDefaultBranch());
            ArgoCdService.ArgoStatus argo = argoCdService.status(gitOps.argoAppName(repo, env));

            result.add(new PipelineStatusDto(
                    repo.getServiceName(),
                    run.workflowName(),
                    run.branch(),
                    run.commitSha(),
                    run.status(),
                    run.conclusion(),
                    gitOps.argoAppName(repo, env),
                    argo.syncStatus(),
                    argo.healthStatus(),
                    run.updatedAt(),
                    run.htmlUrl()
            ));
        }
        return result;
    }
}
