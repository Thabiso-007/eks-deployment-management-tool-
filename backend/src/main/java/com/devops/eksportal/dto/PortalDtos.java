package com.devops.eksportal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class PortalDtos {

    private PortalDtos() {}

    public record EnvironmentDto(
            String slug,
            String label,
            boolean mockEnvironment,
            String eksCluster,
            String namespace,
            String tone,
            String awsAccountId,
            String awsAccountLabel,
            String awsRegion
    ) {}

    public record ActuatorHealthDto(
            String serviceName,
            String environment,
            String url,
            String healthPath,
            int httpStatus,
            String status,
            long latencyMs,
            boolean albHealthy,
            String checkedAt,
            String detail,
            Map<String, String> albHealthCheck
    ) {}

    public record EksClusterDto(
            String name,
            String version,
            String status,
            String endpoint,
            String arn,
            String platformVersion,
            String awsAccountId,
            String awsAccountLabel
    ) {}

    public record AcmDnsValidationRecord(
            String domainName,
            String recordName,
            String recordType,
            String recordValue,
            String validationStatus
    ) {}

    public record AcmCertificateDto(
            String certificateArn,
            String domainName,
            List<String> subjectAlternativeNames,
            String status,
            String environment,
            String inUseByAlb,
            Instant issuedAt,
            Instant notAfter,
            String awsAccountId,
            List<AcmDnsValidationRecord> dnsValidationRecords
    ) {}

    public record AcmCertificateRequest(
            @NotBlank String domainName,
            List<String> subjectAlternativeNames,
            @NotBlank String environment,
            String serviceName,
            boolean autoInjectIntoHelmValues,
            boolean createRoute53ValidationRecords
    ) {}

    public record AlbIngressRuleDto(
            String host,
            String path,
            String pathType,
            String serviceName,
            int servicePort
    ) {}

    public record AlbIngressConfigRequest(
            @NotBlank String serviceName,
            @NotBlank String environment,
            @NotBlank String host,
            String path,
            String scheme,          // internet-facing or internal
            String targetType,      // ip or instance
            String certificateArn,  // ACM ARN
            String sslPolicy,       // ELBSecurityPolicy-TLS13-1-2-2021-06
            String groupName,       // shared ALB IngressGroup name
            String healthcheckPath,
            String wafAclArn,
            boolean commitToGitHub,
            boolean triggerArgoSync
    ) {}

    public record AlbIngressStateDto(
            String serviceName,
            String environment,
            boolean enabled,
            String ingressClassName,
            String host,
            String path,
            String albDnsName,
            String scheme,
            String targetType,
            String certificateArn,
            String sslPolicy,
            String groupName,
            String healthcheckPath,
            Map<String, String> annotations,
            String helmValuesPath,
            String helmYamlSnippet
    ) {}

    public record ContainerImageEntryDto(
            String tag,
            String digest,
            String fullImageRef,
            Instant pushedAt,
            String gitCommitSha,
            String author,
            String workflowRunUrl,
            boolean currentlyRunning
    ) {}

    public record ServiceImageDashboardDto(
            String serviceName,
            String architectureType,
            String environment,
            boolean mockEnvironment,
            boolean hasRunningImage,
            String statusMessage,
            ContainerImageEntryDto latestRunningImage,
            List<ContainerImageEntryDto> recentImages, // Capped at max 5 images
            int desiredReplicas,
            int readyReplicas,
            String argoSyncStatus,
            String argoHealthStatus
    ) {}

    public record ImageRollbackRequest(
            @NotBlank String serviceName,
            @NotBlank String environment,
            @NotBlank String targetImageTag,
            String reason,
            boolean triggerArgoSync
    ) {}

    public record RollbackResultDto(
            String serviceName,
            String environment,
            String previousTag,
            String rolledBackToTag,
            String gitCommitSha,
            String helmValuesFile,
            String argoSyncStatus,
            Instant timestamp
    ) {}

    public record RegisterRepoRequest(
            @NotBlank String serviceName,
            @NotNull String architectureType, // MICROSERVICE, FRONTEND, MONOLITH
            @NotBlank String githubRepoUrl,
            String defaultBranch,
            @NotBlank String helmValuesPathPattern,
            @NotBlank String imageRepository,
            String teamOwner,
            Integer servicePort,
            String healthCheckPath
    ) {}

    public record HelmValuesInspectDto(
            String serviceName,
            String architectureType,
            String environment,
            String resolvedPath,
            String branch,
            String rawYaml,
            String imageRepository,
            String imageTag,
            boolean ingressEnabled,
            String ingressHost,
            String certificateArn
    ) {}

    public record PipelineStatusDto(
            String serviceName,
            String workflowName,
            String branch,
            String commitSha,
            String status,
            String conclusion,
            String argoAppName,
            String argoSyncStatus,
            String argoHealthStatus,
            Instant updatedAt,
            String runUrl
    ) {}
}
