package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.AlbIngressConfigRequest;
import com.devops.eksportal.dto.PortalDtos.AlbIngressStateDto;
import com.devops.eksportal.dto.PortalDtos.HelmValuesInspectDto;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.*;

/**
 * Owns the GitOps contract: resolves the per-environment Helm values file for a
 * registered service, mutates image / ingress / ACM certificate sections and pushes
 * the change back to GitHub so ArgoCD can sync it to the target EKS environment.
 */
@Service
public class HelmValuesGitOpsService {

    private static final Logger log = LoggerFactory.getLogger(HelmValuesGitOpsService.class);

    private static final String ALB_INGRESS_CLASS = "alb";
    private static final String DEFAULT_SSL_POLICY = "ELBSecurityPolicy-TLS13-1-2-2021-06";

    private final RegisteredRepositoryDao repositoryDao;
    private final GitHubContentClient githubClient;
    private final ArgoCdService argoCdService;
    private final ActuatorHealthService actuatorHealthService;
    private final AuditLog audit;

    @Value("${devops.github.default-org:enterprise-org}")
    private String defaultOrg;

    @Value("${devops.github.token:}")
    private String githubToken;

    public HelmValuesGitOpsService(RegisteredRepositoryDao repositoryDao,
                                   GitHubContentClient githubClient,
                                   ArgoCdService argoCdService,
                                   ActuatorHealthService actuatorHealthService,
                                   AuditLog audit) {
        this.repositoryDao = repositoryDao;
        this.githubClient = githubClient;
        this.argoCdService = argoCdService;
        this.actuatorHealthService = actuatorHealthService;
        this.audit = audit;
    }

    /**
     * Resolves a registered repository's values path for one environment.
     *
     * <p>Patterns support three placeholders: {@code {env}} / {@code {environment}} for the
     * environment slug and {@code {service}} for the service name, so a single pattern works for a
     * fleet layout such as {@code .sub/nucleus/{service}/charts/values-{env}.yaml}.</p>
     */
    public String resolveValuesPath(RegisteredRepository repo, EnvironmentName environment) {
        return resolveValuesPath(repo.getHelmValuesPathPattern(), environment, repo.getServiceName());
    }

    public String resolveValuesPath(String pattern, EnvironmentName environment) {
        return resolveValuesPath(pattern, environment, null);
    }

    public String resolveValuesPath(String pattern, EnvironmentName environment, String serviceName) {
        String resolved = pattern
                .replace("{service}", serviceName == null || serviceName.isBlank() ? "" : serviceName)
                .replace("{env}", environment.getSlug())
                .replace("{environment}", environment.getSlug());
        return resolved.replaceAll("^/+", "").replaceAll("/{2,}", "/");
    }

    public RegisteredRepository requireService(String serviceName) {
        return repositoryDao.findByServiceName(serviceName)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Service '" + serviceName + "' is not registered. Register its repository first."));
    }

    public HelmValuesInspectDto inspect(String serviceName, EnvironmentName environment) {
        RegisteredRepository repo = requireService(serviceName);
        String path = resolveValuesPath(repo, environment);
        String yaml = readValues(repo, path);
        Map<String, Object> root = parse(yaml);

        Map<String, Object> image = asMap(root.get("image"));
        Map<String, Object> ingress = asMap(root.get("ingress"));
        String host = firstHost(ingress);

        return new HelmValuesInspectDto(
                repo.getServiceName(),
                repo.getArchitectureType().name(),
                environment.getSlug(),
                path,
                repo.getDefaultBranch(),
                yaml,
                stringOrNull(image.get("repository")),
                stringOrNull(image.get("tag")),
                Boolean.TRUE.equals(ingress.get("enabled")),
                host,
                stringOrNull(ingress.get("certificateArn"))
        );
    }

    /**
     * Rewrites image.tag in values-{env}.yaml and commits it. ArgoCD then reconciles the EKS cluster.
     */
    public String setImageTag(RegisteredRepository repo, EnvironmentName environment, String tag, String reason) {
        String path = resolveValuesPath(repo, environment);
        String current = readValues(repo, path);
        Map<String, Object> root = parse(current);

        Map<String, Object> image = asMap(root.get("image"));
        image.put("repository", stringOrNull(image.get("repository")) != null
                ? image.get("repository")
                : repo.getImageRepository());
        image.put("tag", tag);
        root.put("image", image);

        String updated = dump(root);
        String commitMessage = "chore(deploy): " + repo.getServiceName() + " → " + tag
                + " on " + environment.getSlug()
                + (reason != null && !reason.isBlank() ? " (" + reason + ")" : "");

        String commitSha = githubClient.writeFile(
                owner(repo), repositoryName(repo), path, repo.getDefaultBranch(), updated, commitMessage
        ).commitSha();

        log.info("Rollback values committed service={} env={} tag={} path={} commit={}",
                repo.getServiceName(), environment.getSlug(), tag, path, commitSha);
        return commitSha;
    }

    public AlbIngressStateDto applyIngress(RegisteredRepository repo, EnvironmentName environment,
                                           AlbIngressConfigRequest request) {
        String path = resolveValuesPath(repo, environment);
        String current = readValues(repo, path);
        Map<String, Object> root = parse(current);

        String scheme = defaultIfBlank(request.scheme(), "internet-facing");
        String targetType = defaultIfBlank(request.targetType(), "ip");
        String sslPolicy = defaultIfBlank(request.sslPolicy(), DEFAULT_SSL_POLICY);
        String pathValue = defaultIfBlank(request.path(), "/");
        String healthcheckPath = defaultIfBlank(request.healthcheckPath(), repo.getHealthCheckPath());

        Map<String, String> annotations = new LinkedHashMap<>();
        annotations.put("alb.ingress.kubernetes.io/scheme", scheme);
        annotations.put("alb.ingress.kubernetes.io/target-type", targetType);
        annotations.put("alb.ingress.kubernetes.io/listen-ports", "[{\"HTTPS\":443},{\"HTTP\":80}]");
        annotations.put("alb.ingress.kubernetes.io/ssl-redirect", "443");
        annotations.put("alb.ingress.kubernetes.io/ssl-policy", sslPolicy);
        // Actuator health check: the ALB target group probes the same endpoint the developers see in Spring Boot.
        annotations.putAll(actuatorHealthService.albHealthCheck(healthcheckPath));
        if (request.certificateArn() != null && !request.certificateArn().isBlank()) {
            annotations.put("alb.ingress.kubernetes.io/certificate-arn", request.certificateArn());
        }
        if (request.groupName() != null && !request.groupName().isBlank()) {
            annotations.put("alb.ingress.kubernetes.io/group.name", request.groupName());
            annotations.put("alb.ingress.kubernetes.io/group.order", "10");
        }
        if (request.wafAclArn() != null && !request.wafAclArn().isBlank()) {
            annotations.put("alb.ingress.kubernetes.io/wafv2-acl-arn", request.wafAclArn());
        }

        Map<String, Object> ingress = asMap(root.get("ingress"));
        ingress.put("enabled", true);
        ingress.put("className", ALB_INGRESS_CLASS);
        ingress.put("annotations", annotations);

        Map<String, Object> hostEntry = new LinkedHashMap<>();
        hostEntry.put("host", request.host());
        Map<String, Object> pathEntry = new LinkedHashMap<>();
        pathEntry.put("path", pathValue);
        pathEntry.put("pathType", "Prefix");
        pathEntry.put("servicePort", repo.getServicePort() != null ? repo.getServicePort() : 8080);
        hostEntry.put("paths", List.of(pathEntry));
        ingress.put("hosts", List.of(hostEntry));

        Map<String, Object> tls = new LinkedHashMap<>();
        tls.put("hosts", List.of(request.host()));
        tls.put("secretName", request.host().replace('.', '-') + "-tls");
        ingress.put("tls", List.of(tls));
        if (request.certificateArn() != null && !request.certificateArn().isBlank()) {
            ingress.put("certificateArn", request.certificateArn());
        }
        root.put("ingress", ingress);

        String updated = dump(root);
        String commitShas = githubClient.writeFile(
                owner(repo), repositoryName(repo), path, repo.getDefaultBranch(), updated,
                "feat(ingress): ALB ingress + TLS for " + request.host() + " on " + environment.getSlug()
        ).commitSha();

        audit.ingressUpsert(repo.getServiceName(), environment.getSlug(), request.host(), healthcheckPath,
                request.certificateArn(), commitShas);
        log.info("ALB ingress written service={} env={} host={} path={} healthPath={} valuesPath={} commit={}",
                repo.getServiceName(), environment.getSlug(), request.host(), pathValue,
                healthcheckPath, path, commitShas);

        if (request.triggerArgoSync()) {
            String sync = argoCdService.sync(argoAppName(repo, environment));
            log.info("ArgoCD sync requested app={} result={}", argoAppName(repo, environment), sync);
        }

        return buildIngressState(repo, environment, path, annotations, request.host(), pathValue,
                scheme, targetType, sslPolicy, request.certificateArn(),
                request.groupName(), healthcheckPath, updated, commitShas);
    }

    /**
     * Turns the ingress off in the environment values file (and commits it), so ArgoCD removes the
     * ALB rule. Nothing is deleted from the cluster by the portal itself.
     */
    public String disableIngress(RegisteredRepository repo, EnvironmentName environment) {
        String path = resolveValuesPath(repo, environment);
        String current = readValues(repo, path);
        Map<String, Object> root = parse(current);
        Map<String, Object> ingress = asMap(root.get("ingress"));
        ingress.put("enabled", false);
        root.put("ingress", ingress);

        String commit = githubClient.writeFile(
                owner(repo), repositoryName(repo), path, repo.getDefaultBranch(), dump(root),
                "chore(ingress): disable ALB ingress for " + repo.getServiceName() + " on " + environment.getSlug()
        ).commitSha();

        log.info("ALB ingress disabled service={} env={} path={} commit={}",
                repo.getServiceName(), environment.getSlug(), path, commit);
        return commit;
    }

    public String injectCertificateArn(RegisteredRepository repo, EnvironmentName environment, String certificateArn) {
        String path = resolveValuesPath(repo, environment);
        String current = readValues(repo, path);
        Map<String, Object> root = parse(current);
        Map<String, Object> ingress = asMap(root.get("ingress"));
        ingress.put("certificateArn", certificateArn);
        Map<String, Object> annotations = asMap(ingress.get("annotations"));
        annotations.put("alb.ingress.kubernetes.io/certificate-arn", certificateArn);
        ingress.put("annotations", annotations);
        root.put("ingress", ingress);

        String commit = githubClient.writeFile(
                owner(repo), repositoryName(repo), path, repo.getDefaultBranch(), dump(root),
                "chore(tls): attach ACM certificate " + certificateArn + " on " + environment.getSlug()
        ).commitSha();

        log.info("ACM certificate injected into values service={} env={} arn={} path={} commit={}",
                repo.getServiceName(), environment.getSlug(), certificateArn, path, commit);
        return commit;
    }

    public String argoAppName(RegisteredRepository repo, EnvironmentName environment) {
        String prefix = repo.getArgoAppPrefix() != null && !repo.getArgoAppPrefix().isBlank()
                ? repo.getArgoAppPrefix()
                : repo.getServiceName();
        return prefix + "-" + environment.getSlug();
    }

    public String buildAlbAnnotationsBlock(Map<String, String> annotations) {
        StringBuilder sb = new StringBuilder("  annotations:\n");
        annotations.forEach((k, v) -> sb.append("    ").append(k).append(": \"").append(v).append("\"\n"));
        return sb.toString();
    }

    public static Map<String, Object> parse(String yaml) {
        Object loaded = newYaml().load(yaml);
        if (loaded instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((k, v) -> result.put(String.valueOf(k), v));
            return result;
        }
        return new LinkedHashMap<>();
    }

    public static String dump(Map<String, Object> model) {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(true);
        options.setIndent(2);
        options.setIndicatorIndent(0);
        return newYaml(options).dump(model);
    }

    private static Yaml newYaml() {
        return newYaml(new DumperOptions());
    }

    private static Yaml newYaml(DumperOptions options) {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setAllowDuplicateKeys(false);
        loaderOptions.setMaxAliasesForCollections(200);
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        return new Yaml(new SafeConstructor(loaderOptions), options);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return new LinkedHashMap<>((Map<String, Object>) map);
        }
        return new LinkedHashMap<>();
    }

    private static String firstHost(Map<String, Object> ingress) {
        Object hosts = ingress.get("hosts");
        if (hosts instanceof List<?> list && !list.isEmpty() && list.getFirst() instanceof Map<?, ?> host) {
            Object value = host.get("host");
            return value != null ? String.valueOf(value) : null;
        }
        return null;
    }

    private static String stringOrNull(Object value) {
        return value != null ? String.valueOf(value) : null;
    }

    private static String defaultIfBlank(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }

    public static AlbIngressStateDto buildIngressState(RegisteredRepository repo,
                                                       EnvironmentName environment,
                                                       String path,
                                                       Map<String, String> annotations,
                                                       String host,
                                                       String requestPath,
                                                       String scheme,
                                                       String targetType,
                                                       String sslPolicy,
                                                       String certificateArn,
                                                       String groupName,
                                                       String healthcheckPath,
                                                       String yaml,
                                                       String commitSha) {
        return new AlbIngressStateDto(
                repo.getServiceName(),
                environment.getSlug(),
                true,
                ALB_INGRESS_CLASS,
                host,
                requestPath,
                "k8s-" + repo.getServiceName().replace("-", "") + "-" + environment.getSlug() + "-1234567890."
                        + environment.getEksCluster().replace("_", "-") + ".elb.amazonaws.com",
                scheme,
                targetType,
                certificateArn,
                sslPolicy,
                groupName,
                healthcheckPath,
                annotations,
                path,
                yaml
        );
    }

    public String readValues(RegisteredRepository repo, String path) {
        return githubClient.readFile(owner(repo), repositoryName(repo), path, repo.getDefaultBranch()).decodedContent();
    }

    public String owner(RegisteredRepository repo) {
        return coordinates(repo)[0];
    }

    public String repositoryName(RegisteredRepository repo) {
        return coordinates(repo)[1];
    }

    private String[] coordinates(RegisteredRepository repo) {
        String url = repo.getGithubRepoUrl();
        if (url == null || url.isBlank()) {
            return new String[]{defaultOrg, repo.getServiceName()};
        }
        String cleaned = url.trim();
        if (cleaned.startsWith("git@")) {
            cleaned = cleaned.substring(cleaned.indexOf(':') + 1);
        } else {
            cleaned = cleaned.replaceFirst("^https?://[^/]+/", "");
        }
        if (cleaned.startsWith("api.github.com/repos/")) {
            cleaned = cleaned.substring("api.github.com/repos/".length());
        }
        cleaned = cleaned.replaceAll("\\.git$", "").replaceAll("^/+", "");
        String[] parts = cleaned.split("/");
        if (parts.length >= 2) {
            return new String[]{parts[0], parts[1]};
        }
        return new String[]{defaultOrg, cleaned};
    }

    public boolean hasGitHubToken() {
        return githubToken != null && !githubToken.isBlank();
    }
}
