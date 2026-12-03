package com.devops.eksportal.service;

import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.eks.EksClient;
import software.amazon.awssdk.services.eks.model.Cluster;
import software.amazon.awssdk.services.eks.model.DescribeClusterRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * AWS EKS API integration: inventory of clusters the portal can target, with the Kubernetes
 * version and status so developers can see which environment maps to which control plane.
 */
@Service
public class EksClusterService {

    private final EksClient eksClient;

    public EksClusterService(EksClient eksClient) {
        this.eksClient = eksClient;
    }

    public record ClusterInfo(String name, String version, String status, String endpoint,
                              String arn, String platformVersion) {}

    public List<ClusterInfo> clusters() {
        List<ClusterInfo> result = new ArrayList<>();
        for (String name : eksClient.listClusters().clusters()) {
            Cluster cluster = eksClient.describeCluster(
                    DescribeClusterRequest.builder().name(name).build()).cluster();
            result.add(new ClusterInfo(
                    cluster.name(),
                    cluster.version(),
                    cluster.statusAsString(),
                    cluster.endpoint(),
                    cluster.arn(),
                    cluster.platformVersion()
            ));
        }
        return result;
    }
}
