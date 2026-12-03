package com.devops.eksportal.service;

import com.devops.eksportal.config.KubernetesClientProvider;
import com.devops.eksportal.dto.PortalDtos.AlbIngressStateDto;
import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.networking.v1.HTTPIngressPath;
import io.fabric8.kubernetes.api.model.networking.v1.Ingress;
import io.fabric8.kubernetes.api.model.networking.v1.IngressRule;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads live EKS state through the Kubernetes API, which is what makes the portal show the actual
 * image running in each environment rather than just Helm intent.
 *
 * <p>In the cluster the Fabric8 client uses the pod service account (IRSA). Locally the
 * {@link KubernetesClientProvider} resolves the cluster from the configured kubeconfig, so the same
 * code runs on a laptop against real EKS clusters.</p>
 */
@Service
public class KubernetesEksService {

    private final KubernetesClientProvider clients;

    public KubernetesEksService(KubernetesClientProvider clients) {
        this.clients = clients;
    }

    public record LiveWorkload(
            String namespace,
            String cluster,
            String runningImage,
            String imageDigest,
            int desiredReplicas,
            int readyReplicas,
            String podName,
            boolean found
    ) {}

    public LiveWorkload describeWorkload(String cluster, String namespace, String serviceName) {
        try {
            KubernetesClient kubernetesClient = clients.forCluster(cluster);
            Deployment deployment = kubernetesClient.apps().deployments()
                    .inNamespace(namespace)
                    .withName(serviceName)
                    .get();

            int desired = 0;
            int ready = 0;
            String image = null;
            if (deployment != null) {
                if (deployment.getSpec() != null && deployment.getSpec().getReplicas() != null) {
                    desired = deployment.getSpec().getReplicas();
                }
                if (deployment.getStatus() != null && deployment.getStatus().getReadyReplicas() != null) {
                    ready = deployment.getStatus().getReadyReplicas();
                }
                if (deployment.getSpec() != null && deployment.getSpec().getTemplate() != null
                        && deployment.getSpec().getTemplate().getSpec() != null) {
                    List<Container> containers = deployment.getSpec().getTemplate().getSpec().getContainers();
                    if (containers != null && !containers.isEmpty()) {
                        image = containers.getFirst().getImage();
                    }
                }
            }

            String digest = null;
            String podName = null;
            List<Pod> pods = kubernetesClient.pods()
                    .inNamespace(namespace)
                    .withLabel("app.kubernetes.io/name", serviceName)
                    .list()
                    .getItems();

            Optional<Pod> runningPod = pods.stream()
                    .filter(p -> p.getStatus() != null && "Running".equals(p.getStatus().getPhase()))
                    .findFirst();

            if (runningPod.isPresent()) {
                Pod pod = runningPod.get();
                podName = pod.getMetadata().getName();
                List<ContainerStatus> statuses = pod.getStatus().getContainerStatuses();
                if (statuses != null && !statuses.isEmpty()) {
                    ContainerStatus status = statuses.getFirst();
                    if (status.getImage() != null) {
                        image = status.getImage();
                    }
                    digest = status.getImageID();
                }
            }

            return new LiveWorkload(namespace, cluster, image, digest, desired, ready, podName, image != null);
        } catch (Exception ex) {
            return new LiveWorkload(namespace, cluster, null, null, 0, 0, null, false);
        }
    }

    /**
     * Reads ingress objects (ALB) from the cluster so the portal can show what is actually
     * routed, even when the values file was changed outside the portal.
     */
    public List<AlbIngressStateDto> listAlbIngresses(String cluster, String namespace, String environmentSlug) {
        List<AlbIngressStateDto> result = new ArrayList<>();
        try {
            KubernetesClient kubernetesClient = clients.forCluster(cluster);
            for (Ingress ingress : kubernetesClient.network().v1().ingresses()
                    .inNamespace(namespace).list().getItems()) {
                result.add(mapIngress(ingress, cluster, namespace, environmentSlug));
            }
        } catch (Exception ignored) {
            // Cluster unreachable: return what we have rather than failing the whole dashboard.
        }
        return result;
    }

    private AlbIngressStateDto mapIngress(Ingress ingress, String cluster, String namespace, String environmentSlug) {
        Map<String, String> annotations = ingress.getMetadata() != null
                && ingress.getMetadata().getAnnotations() != null
                ? new LinkedHashMap<>(ingress.getMetadata().getAnnotations())
                : new LinkedHashMap<>();

        Map<String, String> labels = ingress.getMetadata() != null
                && ingress.getMetadata().getLabels() != null
                ? ingress.getMetadata().getLabels()
                : Map.of();

        String serviceName = labels.getOrDefault("app.kubernetes.io/name",
                labels.getOrDefault("app", ingress.getMetadata() != null ? ingress.getMetadata().getName() : "unknown"));

        String host = null;
        String path = "/";
        if (ingress.getSpec() != null && ingress.getSpec().getRules() != null
                && !ingress.getSpec().getRules().isEmpty()) {
            IngressRule rule = ingress.getSpec().getRules().getFirst();
            host = rule.getHost();
            if (rule.getHttp() != null && rule.getHttp().getPaths() != null
                    && !rule.getHttp().getPaths().isEmpty()) {
                HTTPIngressPath ingressPath = rule.getHttp().getPaths().getFirst();
                path = ingressPath.getPath() != null ? ingressPath.getPath() : "/";
            }
        }

        String albDns = null;
        if (ingress.getStatus() != null && ingress.getStatus().getLoadBalancer() != null
                && ingress.getStatus().getLoadBalancer().getIngress() != null
                && !ingress.getStatus().getLoadBalancer().getIngress().isEmpty()) {
            albDns = ingress.getStatus().getLoadBalancer().getIngress().getFirst().getHostname();
        }

        String helmPath = "helm/values-" + environmentSlug + ".yaml";
        String yaml = "# live cluster state read from the Kubernetes API\n"
                + "name: " + (ingress.getMetadata() != null ? ingress.getMetadata().getName() : serviceName) + "\n"
                + "namespace: " + namespace + "\n"
                + "cluster: " + cluster + "\n"
                + "readAt: " + Instant.now() + "\n";

        return new AlbIngressStateDto(
                serviceName,
                environmentSlug,
                true,
                ingress.getSpec() != null && ingress.getSpec().getIngressClassName() != null
                        ? ingress.getSpec().getIngressClassName() : "alb",
                host,
                path,
                albDns,
                annotations.getOrDefault("alb.ingress.kubernetes.io/scheme", "internal"),
                annotations.getOrDefault("alb.ingress.kubernetes.io/target-type", "ip"),
                annotations.get("alb.ingress.kubernetes.io/certificate-arn"),
                annotations.getOrDefault("alb.ingress.kubernetes.io/ssl-policy", "ELBSecurityPolicy-TLS13-1-2-2021-06"),
                annotations.get("alb.ingress.kubernetes.io/group.name"),
                annotations.getOrDefault("alb.ingress.kubernetes.io/healthcheck-path", "/"),
                annotations,
                helmPath,
                yaml
        );
    }

    public List<String> listIngressHosts(String namespace) {
        List<String> hosts = new ArrayList<>();
        try {
            clients.defaultClient().network().v1().ingresses().inNamespace(namespace).list().getItems()
                    .forEach(ingress -> {
                        if (ingress.getSpec() != null && ingress.getSpec().getRules() != null) {
                            ingress.getSpec().getRules().forEach(rule -> {
                                if (rule.getHost() != null) {
                                    hosts.add(rule.getHost());
                                }
                            });
                        }
                    });
        } catch (Exception ignored) {
            // Cluster unreachable (no kubeconfig locally, or an RBAC gap) should not break the portal.
        }
        return hosts;
    }
}
