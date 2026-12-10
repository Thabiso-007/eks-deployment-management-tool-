package com.devops.eksportal.service;

import com.devops.eksportal.config.KubernetesClientProvider;
import com.devops.eksportal.dto.PortalDtos.AlbIngressStateDto;
import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.ReplicaSet;
import io.fabric8.kubernetes.api.model.networking.v1.HTTPIngressPath;
import io.fabric8.kubernetes.api.model.networking.v1.Ingress;
import io.fabric8.kubernetes.api.model.networking.v1.IngressRule;
import io.fabric8.kubernetes.client.KubernetesClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
@Slf4j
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

            log.debug("Live workload cluster={} namespace={} service={} image={} ready={}/{} pod={}",
                    cluster, namespace, serviceName, image, ready, desired, podName);
            return new LiveWorkload(namespace, cluster, image, digest, desired, ready, podName, image != null);
        } catch (Exception ex) {
            log.warn("Live workload lookup failed cluster={} namespace={} service={}: {} — reporting no image running",
                    cluster, namespace, serviceName, ex.getMessage());
            return new LiveWorkload(namespace, cluster, null, null, 0, 0, null, false);
        }
    }

    /**
     * One image the environment has actually run, reconstructed from the deployment's
     * ReplicaSet revisions.
     */
    public record ImageRevision(
            String image,
            String tag,
            String digest,
            long revision,
            Instant deployedAt,
            String changeCause,
            int readyReplicas
    ) {}

    /**
     * Image history straight from EKS: every rollout leaves a ReplicaSet behind, and each one still
     * carries the image it was created with plus its {@code deployment.kubernetes.io/revision}
     * annotation. That makes the cluster — not the registry — the source of truth for "which images
     * has this environment run", so no JFrog/GHCR credentials (and no daily-rotating admin password)
     * are needed to populate the five-slot history.
     *
     * <p>ReplicaSets are matched through the Deployment's owner UID so unrelated workloads in the
     * namespace are ignored. Digests are filled in for revisions whose pods are still around (pods
     * expose {@code status.imageID}); older revisions may have none, which the UI shows as “—”.</p>
     */
    public List<ImageRevision> imageHistory(String cluster, String namespace, String serviceName, int limit) {
        try {
            KubernetesClient kubernetesClient = clients.forCluster(cluster);
            Deployment deployment = kubernetesClient.apps().deployments()
                    .inNamespace(namespace)
                    .withName(serviceName)
                    .get();
            if (deployment == null) {
                return List.of();
            }

            String deploymentUid = deployment.getMetadata() != null ? deployment.getMetadata().getUid() : null;
            Map<String, String> digests = imageDigests(kubernetesClient, namespace, serviceName);

            // image -> revision, keeping the newest revision for a repeated image
            Map<String, ImageRevision> newestPerImage = new LinkedHashMap<>();
            for (ReplicaSet replicaSet : kubernetesClient.apps().replicaSets()
                    .inNamespace(namespace).list().getItems()) {
                if (!belongsToDeployment(replicaSet, deploymentUid, serviceName)) {
                    continue;
                }
                String image = firstImage(replicaSet);
                if (image == null) {
                    continue;
                }
                long revision = revisionOf(replicaSet);
                ImageRevision candidate = new ImageRevision(
                        image,
                        tagOf(image),
                        digests.get(image),
                        revision,
                        deployedAt(replicaSet),
                        changeCause(replicaSet),
                        readyReplicas(replicaSet)
                );
                ImageRevision existing = newestPerImage.get(image);
                if (existing == null || candidate.revision() > existing.revision()) {
                    newestPerImage.put(image, candidate);
                }
            }

            return newestPerImage.values().stream()
                    .sorted(Comparator.comparingLong(ImageRevision::revision).reversed()
                            .thenComparing(ImageRevision::deployedAt, Comparator.reverseOrder()))
                    .limit(Math.max(1, limit))
                    .toList();
        } catch (Exception ex) {
            // Cluster unreachable or RBAC gap: the dashboard falls back to the running image only.
            log.warn("ReplicaSet history unavailable cluster={} namespace={} service={}: {}",
                    cluster, namespace, serviceName, ex.getMessage());
            return List.of();
        }
    }

    private Map<String, String> imageDigests(KubernetesClient kubernetesClient, String namespace, String serviceName) {
        Map<String, String> digests = new HashMap<>();
        try {
            for (Pod pod : kubernetesClient.pods().inNamespace(namespace)
                    .withLabel("app.kubernetes.io/name", serviceName).list().getItems()) {
                if (pod.getStatus() == null || pod.getStatus().getContainerStatuses() == null) {
                    continue;
                }
                for (ContainerStatus status : pod.getStatus().getContainerStatuses()) {
                    if (status.getImage() != null && status.getImageID() != null) {
                        digests.putIfAbsent(status.getImage(), status.getImageID());
                    }
                }
            }
        } catch (Exception ex) {
            // Pods missing (scaled to zero / terminated) simply means no digest for older revisions.
            log.debug("No image digests for namespace={} service={}: {}", namespace, serviceName, ex.getMessage());
        }
        return digests;
    }

    private static boolean belongsToDeployment(ReplicaSet replicaSet, String deploymentUid, String serviceName) {
        if (replicaSet.getMetadata() == null) {
            return false;
        }
        if (deploymentUid != null && replicaSet.getMetadata().getOwnerReferences() != null) {
            return replicaSet.getMetadata().getOwnerReferences().stream()
                    .anyMatch(ref -> deploymentUid.equals(ref.getUid()));
        }
        Map<String, String> labels = replicaSet.getMetadata().getLabels();
        return labels != null && serviceName.equals(labels.get("app.kubernetes.io/name"));
    }

    private static String firstImage(ReplicaSet replicaSet) {
        if (replicaSet.getSpec() == null || replicaSet.getSpec().getTemplate() == null
                || replicaSet.getSpec().getTemplate().getSpec() == null) {
            return null;
        }
        List<Container> containers = replicaSet.getSpec().getTemplate().getSpec().getContainers();
        return containers == null || containers.isEmpty() ? null : containers.getFirst().getImage();
    }

    private static String tagOf(String image) {
        int colon = image.lastIndexOf(':');
        int slash = image.lastIndexOf('/');
        return colon > slash ? image.substring(colon + 1) : "latest";
    }

    private static long revisionOf(ReplicaSet replicaSet) {
        Map<String, String> annotations = replicaSet.getMetadata() != null
                ? replicaSet.getMetadata().getAnnotations() : null;
        String revision = annotations != null ? annotations.get("deployment.kubernetes.io/revision") : null;
        try {
            return revision != null ? Long.parseLong(revision) : 0L;
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static String changeCause(ReplicaSet replicaSet) {
        Map<String, String> annotations = replicaSet.getMetadata() != null
                ? replicaSet.getMetadata().getAnnotations() : null;
        return annotations != null ? annotations.get("kubernetes.io/change-cause") : null;
    }

    private static int readyReplicas(ReplicaSet replicaSet) {
        if (replicaSet.getStatus() == null || replicaSet.getStatus().getReadyReplicas() == null) {
            return 0;
        }
        return replicaSet.getStatus().getReadyReplicas();
    }

    private static Instant deployedAt(ReplicaSet replicaSet) {
        String timestamp = replicaSet.getMetadata() != null
                ? replicaSet.getMetadata().getCreationTimestamp() : null;
        try {
            return timestamp != null ? Instant.parse(timestamp) : Instant.EPOCH;
        } catch (RuntimeException ex) {
            return Instant.EPOCH;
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
        } catch (Exception ex) {
            // Cluster unreachable: return what we have rather than failing the whole dashboard.
            log.warn("ALB ingress listing failed cluster={} namespace={}: {}", cluster, namespace, ex.getMessage());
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
        } catch (Exception ex) {
            // Cluster unreachable (no kubeconfig locally, or an RBAC gap) should not break the portal.
            log.warn("Ingress host listing failed namespace={}: {}", namespace, ex.getMessage());
        }
        return hosts;
    }
}
