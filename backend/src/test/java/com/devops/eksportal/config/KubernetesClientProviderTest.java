package com.devops.eksportal.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Local development runs against a kubeconfig, production runs against the pod service account.
 * These tests pin the resolution rules without ever opening a connection to a cluster.
 */
class KubernetesClientProviderTest {

    private static final String KUBECONFIG = """
            apiVersion: v1
            kind: Config
            current-context: dev-sandbox
            contexts:
              - name: dev-sandbox
                context:
                  cluster: eks-dev-sandbox
                  user: dev
              - name: arn:aws:eks:af-south-1:123456789012:cluster/eks-prod-cluster
                context:
                  cluster: eks-prod-cluster
                  user: prod
            clusters: []
            users: []
            """;

    @Test
    void readsTheContextsDeclaredInTheKubeconfig(@TempDir Path tempDir) throws Exception {
        Path kubeconfig = tempDir.resolve("config");
        Files.writeString(kubeconfig, KUBECONFIG);

        KubernetesClientProvider provider = new KubernetesClientProvider(false, kubeconfig.toString(), "");

        assertThat(provider.mode()).isEqualTo("kubeconfig");
        assertThat(provider.kubeconfigPath()).isEqualTo(kubeconfig.toString());
        assertThat(provider.contexts())
                .containsExactly("dev-sandbox", "arn:aws:eks:af-south-1:123456789012:cluster/eks-prod-cluster");
        assertThat(provider.pinnedContext()).isEmpty();
    }

    @Test
    void inClusterModeIgnoresTheKubeconfigPath() {
        KubernetesClientProvider provider = new KubernetesClientProvider(true, "/var/run/config", "");

        assertThat(provider.mode()).isEqualTo("in-cluster");
        assertThat(provider.kubeconfigPath()).isEmpty();
        assertThat(provider.contexts()).isEmpty();
    }

    @Test
    void fallsBackToTheDefaultResolutionWhenNoPathIsConfigured() {
        KubernetesClientProvider provider = new KubernetesClientProvider(false, "", "");

        assertThat(provider.mode()).isEqualTo("default-kubeconfig");
        assertThat(provider.kubeconfigPath()).isEmpty();
    }

    @Test
    void expandsTheHomeDirectoryAndSurvivesAMissingFile() {
        KubernetesClientProvider provider =
                new KubernetesClientProvider(false, "~/does-not-exist-kubeconfig", "prod");

        assertThat(provider.kubeconfigPath()).startsWith(System.getProperty("user.home"));
        assertThat(provider.kubeconfigPath()).endsWith("does-not-exist-kubeconfig");
        assertThat(provider.pinnedContext()).isEqualTo("prod");
        assertThat(provider.contexts()).isEmpty();
    }
}
