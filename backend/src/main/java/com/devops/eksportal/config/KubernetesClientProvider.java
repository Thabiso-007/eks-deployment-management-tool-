package com.devops.eksportal.config;

import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides how the portal talks to Kubernetes.
 *
 * <ul>
 *   <li><b>In the cluster</b> ({@code devops.eks.in-cluster=true}, set by the Helm chart): the pod
 *       service account is used through IRSA, and {@code kubeconfig-path} is ignored.</li>
 *   <li><b>Locally</b> ({@code in-cluster=false}): the {@code EKS_KUBECONFIG_PATH} file is used, so a
 *       developer can point the portal at real EKS clusters with no Docker and no in-cluster
 *       deployment. When the path is empty, the normal {@code ~/.kube/config} /
 *       {@code KUBECONFIG} resolution applies.</li>
 * </ul>
 *
 * <p>A kubeconfig produced by {@code aws eks update-kubeconfig} holds one context per cluster.
 * The provider maps each environment's cluster name to a matching context (an exact name, an
 * alias such as {@code dev/eks-dev-sandbox}, or the default
 * {@code arn:aws:eks:...:cluster/eks-dev-sandbox} form) and keeps one client per context, so the
 * portal can show dev, sit and prod side by side while a developer runs the backend on a laptop.
 * {@code EKS_KUBECONFIG_CONTEXT} pins every environment to a single context when that is not
 * wanted.</p>
 */
@Component
public class KubernetesClientProvider {

    private static final Logger log = LoggerFactory.getLogger(KubernetesClientProvider.class);

    private final boolean inCluster;
    private final String kubeconfigPath;
    private final String contextOverride;
    private final List<String> contexts = new ArrayList<>();
    private final Map<String, KubernetesClient> clients = new ConcurrentHashMap<>();

    public KubernetesClientProvider(
            @Value("${devops.eks.in-cluster:false}") boolean inCluster,
            @Value("${devops.eks.kubeconfig-path:}") String kubeconfigPath,
            @Value("${devops.eks.kubeconfig-context:}") String kubeconfigContext) {
        this.inCluster = inCluster;
        this.kubeconfigPath = expandHome(kubeconfigPath);
        this.contextOverride = kubeconfigContext == null ? "" : kubeconfigContext.trim();

        if (usesKubeconfig() && !kubeconfigFileReadable()) {
            log.warn("devops.eks.kubeconfig-path={} is not readable — falling back to the default "
                    + "~/.kube/config resolution", this.kubeconfigPath);
        }
        if (usesKubeconfig()) {
            this.contexts.addAll(readContexts(this.kubeconfigPath));
            log.info("Kubernetes access: kubeconfig path={} contexts={} pinnedContext={}",
                    this.kubeconfigPath, contexts,
                    contextOverride.isBlank() ? "auto (per cluster)" : contextOverride);
        } else {
            log.info("Kubernetes access: {} (kubeconfig-path {})",
                    inCluster ? "in-cluster service account" : "default kubeconfig resolution",
                    this.kubeconfigPath.isBlank() ? "not set" : this.kubeconfigPath);
        }
    }

    /** Kubernetes access mode, surfaced by {@code GET /api/portal/config} and the sidebar. */
    public String mode() {
        if (inCluster) {
            return "in-cluster";
        }
        return kubeconfigPath.isBlank() ? "default-kubeconfig" : "kubeconfig";
    }

    public String kubeconfigPath() {
        return inCluster ? "" : kubeconfigPath;
    }

    public String pinnedContext() {
        return contextOverride;
    }

    public List<String> contexts() {
        return List.copyOf(contexts);
    }

    /**
     * Client for one target cluster. With a kubeconfig in use, the context named after the cluster
     * is preferred; otherwise the kubeconfig's current context (or the in-cluster config) is used.
     */
    public KubernetesClient forCluster(String cluster) {
        if (!usesKubeconfig()) {
            return defaultClient();
        }
        String context = resolveContext(cluster);
        if (context == null) {
            return defaultClient();
        }
        return clients.computeIfAbsent(context, this::buildClient);
    }

    public KubernetesClient defaultClient() {
        return clients.computeIfAbsent("", this::buildClient);
    }

    private String resolveContext(String cluster) {
        if (!contextOverride.isBlank()) {
            return contextOverride;
        }
        if (cluster == null || cluster.isBlank() || contexts.isEmpty()) {
            return null;
        }
        String wanted = cluster.toLowerCase(Locale.ROOT);
        for (String context : contexts) {
            String candidate = context.toLowerCase(Locale.ROOT);
            if (candidate.equals(wanted) || candidate.endsWith("/" + wanted) || candidate.endsWith(":" + wanted)) {
                return context;
            }
        }
        return null;
    }

    private KubernetesClient buildClient(String context) {
        Config config = resolveConfig(context);
        KubernetesClient client = new KubernetesClientBuilder().withConfig(config).build();
        log.info("Kubernetes client ready context={} masterUrl={}",
                context.isEmpty() ? "<current>" : context, config.getMasterUrl());
        return client;
    }

    private Config resolveConfig(String context) {
        String selected = context == null || context.isBlank() ? null : context;

        if (usesKubeconfig() && kubeconfigFileReadable()) {
            Config fromFile = readKubeconfig(selected);
            if (fromFile == null && selected != null) {
                // The pinned/matched context is gone — fall back to the kubeconfig's current context.
                fromFile = readKubeconfig(null);
            }
            if (fromFile != null) {
                return fromFile;
            }
        }

        try {
            return Config.autoConfigure(selected);
        } catch (RuntimeException ex) {
            log.warn("Could not auto-configure Kubernetes client for context={}: {} — using defaults",
                    context, ex.getMessage());
            return new ConfigBuilder().build();
        }
    }

    private Config readKubeconfig(String context) {
        try {
            return Config.fromKubeconfig(context, Files.readString(Paths.get(kubeconfigPath)), kubeconfigPath);
        } catch (Exception ex) {
            log.warn("Could not build a Kubernetes config from {} (context={}): {}",
                    kubeconfigPath, context == null ? "<current>" : context, ex.getMessage());
            return null;
        }
    }

    private boolean kubeconfigFileReadable() {
        return Files.isReadable(Paths.get(kubeconfigPath));
    }

    private boolean usesKubeconfig() {
        return !inCluster && !kubeconfigPath.isBlank();
    }

    private static List<String> readContexts(String path) {
        List<String> names = new ArrayList<>();
        try (InputStream stream = Files.newInputStream(Paths.get(path))) {
            Object loaded = new Yaml().load(stream);
            if (!(loaded instanceof Map<?, ?> root)) {
                return names;
            }
            if (!(root.get("contexts") instanceof List<?> entries)) {
                return names;
            }
            for (Object entry : entries) {
                if (entry instanceof Map<?, ?> context && context.get("name") instanceof String name
                        && !name.isBlank()) {
                    names.add(name);
                }
            }
        } catch (Exception ex) {
            log.warn("Could not read kubeconfig contexts from {}: {}", path, ex.getMessage());
        }
        return names;
    }

    private static String expandHome(String path) {
        if (path == null) {
            return "";
        }
        String trimmed = path.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String home = System.getProperty("user.home", "");
        if (trimmed.equals("~")) {
            return home;
        }
        if (trimmed.startsWith("~/") || trimmed.startsWith("~\\")) {
            return home + trimmed.substring(1);
        }
        return trimmed;
    }

    @PreDestroy
    void close() {
        clients.values().forEach(client -> {
            try {
                client.close();
            } catch (RuntimeException ex) {
                log.debug("Error closing Kubernetes client: {}", ex.getMessage());
            }
        });
        clients.clear();
    }
}
