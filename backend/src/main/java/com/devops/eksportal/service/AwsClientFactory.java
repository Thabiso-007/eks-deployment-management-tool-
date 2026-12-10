package com.devops.eksportal.service;

import com.devops.eksportal.config.AwsAccountProperties;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.service.AwsAccountCatalog.AwsTarget;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.acm.AcmClient;
import software.amazon.awssdk.services.eks.EksClient;
import software.amazon.awssdk.services.route53.Route53Client;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.auth.StsAssumeRoleCredentialsProvider;
import software.amazon.awssdk.services.sts.model.AssumeRoleRequest;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hands out AWS clients bound to the account of a given environment.
 *
 * <p>The portal is deployed once (in the platform account) but issues ACM certificates, writes Route 53
 * validation records and reads EKS clusters in the environment's own account: the seven non-production
 * environments share one account, production has a separate one. Each client therefore gets
 * credentials from the STS assume-role provider for that account, and the clients are cached per
 * account so a page load does not create a dozen SDK instances.</p>
 *
 * <p>With no account configured the portal falls back to its own credentials (IRSA in the cluster),
 * which keeps a single-account installation working unchanged.</p>
 */
@Slf4j
@Component
public class AwsClientFactory {

    private final AwsAccountCatalog catalog;
    private final AwsAccountProperties properties;

    private final Map<String, AcmClient> acmClients = new ConcurrentHashMap<>();
    private final Map<String, Route53Client> route53Clients = new ConcurrentHashMap<>();
    private final Map<String, EksClient> eksClients = new ConcurrentHashMap<>();
    private final Map<String, StsClient> stsClients = new ConcurrentHashMap<>();

    public AwsClientFactory(AwsAccountCatalog catalog, AwsAccountProperties properties) {
        this.catalog = catalog;
        this.properties = properties;
    }

    public AwsTarget target(EnvironmentName environment) {
        return catalog.targetFor(environment);
    }

    public AcmClient acm(EnvironmentName environment) {
        AwsTarget target = catalog.targetFor(environment);
        return acmClients.computeIfAbsent(target.key(), key -> {
            log.debug("Creating ACM client for env={} account={} region={}",
                    environment.getSlug(), target.label(), target.region());
            return AcmClient.builder()
                    .region(Region.of(target.region()))
                    .credentialsProvider(credentials(target))
                    .build();
        });
    }

    public Route53Client route53(EnvironmentName environment) {
        AwsTarget target = catalog.targetFor(environment);
        return route53Clients.computeIfAbsent(target.key(), key -> {
            log.debug("Creating Route 53 client for env={} account={}", environment.getSlug(), target.label());
            return Route53Client.builder()
                    .region(Region.AWS_GLOBAL)
                    .credentialsProvider(credentials(target))
                    .build();
        });
    }

    public EksClient eks(EnvironmentName environment) {
        return eks(catalog.targetFor(environment));
    }

    public EksClient eks(AwsTarget target) {
        return eksClients.computeIfAbsent(target.key(), key -> {
            log.debug("Creating EKS client for account={} region={}", target.label(), target.region());
            return EksClient.builder()
                    .region(Region.of(target.region()))
                    .credentialsProvider(credentials(target))
                    .build();
        });
    }

    /**
     * Cross-account: assume the environment's role. Same account: the portal's own identity (IRSA in
     * the cluster, an AWS profile locally).
     */
    private AwsCredentialsProvider credentials(AwsTarget target) {
        if (!target.crossAccount()) {
            return DefaultCredentialsProvider.create();
        }
        AssumeRoleRequest request = AssumeRoleRequest.builder()
                .roleArn(target.roleArn())
                .roleSessionName("eks-devops-portal-" + target.environment().getSlug())
                .durationSeconds(sessionSeconds())
                .build();
        return StsAssumeRoleCredentialsProvider.builder()
                .stsClient(sts(target.region()))
                .refreshRequest(request)
                .build();
    }

    private StsClient sts(String region) {
        return stsClients.computeIfAbsent(region, key -> StsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build());
    }

    private int sessionSeconds() {
        int minutes = Math.max(15, properties.getAssumeRoleSessionMinutes());
        return Math.min(minutes, 720) * 60;
    }

    @PreDestroy
    void close() {
        acmClients.values().forEach(AcmClient::close);
        route53Clients.values().forEach(Route53Client::close);
        eksClients.values().forEach(EksClient::close);
        stsClients.values().forEach(StsClient::close);
        acmClients.clear();
        route53Clients.clear();
        eksClients.clear();
        stsClients.clear();
        log.debug("AWS clients closed");
    }
}
