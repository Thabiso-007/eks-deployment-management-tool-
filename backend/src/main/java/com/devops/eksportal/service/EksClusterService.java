package com.devops.eksportal.service;

import com.devops.eksportal.service.AwsAccountCatalog.AwsTarget;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.eks.EksClient;
import software.amazon.awssdk.services.eks.model.Cluster;
import software.amazon.awssdk.services.eks.model.DescribeClusterRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * AWS EKS API integration: inventory of the control planes the portal can target.
 *
 * <p>Clusters are account-scoped, and the estate spans more than one account (the seven
 * non-production environments share one, production has its own), so the inventory walks each
 * distinct account with that account's credentials and labels every cluster with where it lives.</p>
 */
@Slf4j
@Service
public class EksClusterService {

    private final AwsClientFactory awsClients;
    private final AwsAccountCatalog accounts;

    public EksClusterService(AwsClientFactory awsClients, AwsAccountCatalog accounts) {
        this.awsClients = awsClients;
        this.accounts = accounts;
    }

    public record ClusterInfo(String name, String version, String status, String endpoint,
                              String arn, String platformVersion, String awsAccountId, String awsAccountLabel) {}

    public List<ClusterInfo> clusters() {
        List<ClusterInfo> result = new ArrayList<>();
        for (AwsTarget target : accounts.distinctAccounts()) {
            EksClient eksClient = awsClients.eks(target);
            try {
                for (String name : eksClient.listClusters().clusters()) {
                    Cluster cluster = eksClient.describeCluster(
                            DescribeClusterRequest.builder().name(name).build()).cluster();
                    log.debug("EKS cluster name={} version={} status={} account={} region={}",
                            name, cluster.version(), cluster.statusAsString(), target.label(), target.region());
                    result.add(new ClusterInfo(
                            cluster.name(),
                            cluster.version(),
                            cluster.statusAsString(),
                            cluster.endpoint(),
                            cluster.arn(),
                            cluster.platformVersion(),
                            target.accountId(),
                            target.label()
                    ));
                }
            } catch (Exception ex) {
                // One account without permissions must not hide the clusters of the others.
                log.warn("EKS cluster inventory failed account={} region={}: {}",
                        target.label(), target.region(), ex.getMessage());
            }
        }
        log.debug("EKS cluster inventory size={} accounts={}", result.size(), accounts.distinctAccounts().size());
        return result;
    }
}
