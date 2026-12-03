package com.devops.eksportal.service;

import com.devops.eksportal.dto.PortalDtos.*;
import com.devops.eksportal.model.EnvironmentName;
import com.devops.eksportal.model.RegisteredRepository;
import com.devops.eksportal.model.ServiceArchitectureType;
import com.devops.eksportal.repository.RegisteredRepositoryDao;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deterministic sandbox data used when {@code devops.aws.mock-mode=true}, so the portal is
 * fully explorable (dev, dev-1, dev-2, dev-3, sit, uat, hotfix, prod) without live AWS,
 * EKS, GHCR or GitHub credentials. Every mutation is held in memory for the session.
 */
@Service
public class PortalDemoService {

    private static final Logger log = LoggerFactory.getLogger(PortalDemoService.class);

    private static final List<String> MOCK_ENVS = List.of("dev", "dev-1", "dev-2", "dev-3");
    private static final List<String> PROMOTION_ENVS = List.of("sit", "uat", "hotfix", "prod");

    private final RegisteredRepositoryDao repositoryDao;
    private final ActuatorHealthService actuatorHealthService;

    @Value("${devops.aws.mock-mode:true}")
    private boolean mockMode;

    private final Map<String, List<ContainerImageEntryDto>> images = new ConcurrentHashMap<>();
    private final Map<String, AlbIngressStateDto> ingresses = new ConcurrentHashMap<>();
    private final Map<String, List<AcmCertificateDto>> certificates = new ConcurrentHashMap<>();

    private static final Map<String, List<String>> TAG_CATALOG = new LinkedHashMap<>();
    private static final Map<String, String> DIGEST_SUFFIX = new HashMap<>();

    static {
        TAG_CATALOG.put("payments-api", List.of("2.14.3", "2.14.2", "2.13.9", "2.13.5", "2.12.0"));
        TAG_CATALOG.put("customer-portal", List.of("5.2.0", "5.1.4", "5.1.2", "5.0.9", "5.0.1"));
        TAG_CATALOG.put("orders-api", List.of("1.9.0", "1.8.7", "1.8.3", "1.7.9", "1.7.1"));
        TAG_CATALOG.put("notification-worker", List.of("3.4.1", "3.4.0", "3.3.6", "3.3.2", "3.2.8"));
        TAG_CATALOG.put("invoice-monolith", List.of("7.21.4", "7.21.1", "7.20.8", "7.20.2", "7.19.6"));
        TAG_CATALOG.put("reporting-batch", List.of("0.9.2", "0.9.1", "0.9.0", "0.8.7", "0.8.5"));
        TAG_CATALOG.put("loyalty-api", List.of("1.2.5", "1.2.4", "1.2.2", "1.1.9", "1.1.5"));
    }

    public PortalDemoService(RegisteredRepositoryDao repositoryDao,
                             ActuatorHealthService actuatorHealthService) {
        this.repositoryDao = repositoryDao;
        this.actuatorHealthService = actuatorHealthService;
    }

    @PostConstruct
    public void seed() {
        if (!mockMode) {
            return;
        }
        if (repositoryDao.count() == 0) {
            repositoryDao.save(repo("payments-api", ServiceArchitectureType.MICROSERVICE,
                    "https://github.com/enterprise-org/payments-api", "helm/values-{env}.yaml",
                    "ghcr.io/enterprise-org/payments-api", "payments-api", "payments-squad", 8080, "/actuator/health"));
            repositoryDao.save(repo("customer-portal", ServiceArchitectureType.FRONTEND,
                    "https://github.com/enterprise-org/customer-portal", "deploy/helm/values-{env}.yaml",
                    "ghcr.io/enterprise-org/customer-portal", "customer-portal", "web-experience", 80, "/"));
            repositoryDao.save(repo("orders-api", ServiceArchitectureType.MICROSERVICE,
                    "https://github.com/enterprise-org/orders-api", "charts/orders-api/values-{env}.yaml",
                    "ghcr.io/enterprise-org/orders-api", "orders-api", "order-squad", 8080, "/actuator/health"));
            repositoryDao.save(repo("notification-worker", ServiceArchitectureType.MICROSERVICE,
                    "https://github.com/enterprise-org/notification-worker", "helm/values-{env}.yaml",
                    "ghcr.io/enterprise-org/notification-worker", "notification-worker", "platform-messaging", 8080,
                    "/actuator/health"));
            repositoryDao.save(repo("invoice-monolith", ServiceArchitectureType.MONOLITH,
                    "https://github.com/enterprise-org/invoice-monolith", "deploy/legacy/values-{env}.yaml",
                    "ghcr.io/enterprise-org/invoice-monolith", "invoice-monolith", "billing-core", 9090, "/health"));
            repositoryDao.save(repo("reporting-batch", ServiceArchitectureType.MONOLITH,
                    "https://github.com/enterprise-org/reporting-batch", "helm/values-{env}.yaml",
                    "ghcr.io/enterprise-org/reporting-batch", "reporting-batch", "data-platform", 8081, "/health"));
            repositoryDao.save(repo("loyalty-api", ServiceArchitectureType.MICROSERVICE,
                    "https://github.com/enterprise-org/loyalty-api", "helm/values-{env}.yaml",
                    "ghcr.io/enterprise-org/loyalty-api", "loyalty-api", "rewards-squad", 8080,
                    "/actuator/health"));
        }
        TAG_CATALOG.forEach((service, tags) -> {
            String digestBase = "sha256:" + Integer.toHexString(Objects.hash(service));
            DIGEST_SUFFIX.put(service, digestBase + "00000000000000000000000000000000000000000000");
        });
        seedCertificates();
        seedIngresses();
        log.info("Sandbox mode active: seeded {} repositories, {} certificates and {} ALB ingresses across {} environments",
                repositoryDao.count(), certificates.values().stream().mapToInt(List::size).sum(),
                ingresses.size(), concat(MOCK_ENVS, PROMOTION_ENVS));
    }

    private RegisteredRepository repo(String service, ServiceArchitectureType type, String url, String pattern,
                                      String image, String argo, String team, int port, String health) {
        RegisteredRepository r = new RegisteredRepository();
        r.setServiceName(service);
        r.setArchitectureType(type);
        r.setGithubRepoUrl(url);
        r.setDefaultBranch("main");
        r.setHelmValuesPathPattern(pattern);
        r.setGhcrImageName(image);
        r.setArgoAppPrefix(argo);
        r.setTeamOwner(team);
        r.setServicePort(port);
        r.setHealthCheckPath(health);
        r.setRegisteredAt(Instant.now().minus(120, ChronoUnit.DAYS));
        return r;
    }

    public boolean isMockEnvironment(String envSlug) {
        return MOCK_ENVS.contains(envSlug);
    }

    public int envIndex(String envSlug) {
        return switch (envSlug) {
            case "dev", "dev-1" -> 0;
            case "dev-2", "dev-3" -> 1;
            case "sit", "uat" -> 2;
            case "hotfix" -> 3;
            case "prod" -> 3;
            default -> 1;
        };
    }

    private boolean hasNoImage(String service, String env) {
        if ("notification-worker".equals(service)) {
            return env.equals("dev-2") || env.equals("dev-3");
        }
        if ("reporting-batch".equals(service)) {
            return env.equals("hotfix");
        }
        return false;
    }

    private String key(String service, String env) {
        return service + "|" + env;
    }

    public List<ContainerImageEntryDto> imagesFor(String service, String env) {
        return images.computeIfAbsent(key(service, env), k -> generateImages(service, env));
    }

    private List<ContainerImageEntryDto> generateImages(String service, String env) {
        if (hasNoImage(service, env)) {
            return List.of();
        }
        List<String> tags = TAG_CATALOG.getOrDefault(service, List.of("1.0.0", "0.9.0", "0.8.0", "0.7.0", "0.6.0"));
        int offset = Math.min(envIndex(env), 2);
        List<ContainerImageEntryDto> entries = new ArrayList<>();
        String shaPrefix = Integer.toHexString(Math.abs((service + env).hashCode()));
        for (int i = 0; i < Math.min(5, tags.size() - offset); i++) {
            String tag = tags.get(offset + i);
            String sha = (shaPrefix + "0000000000000000000000000000000000000000").substring(0, 40);
            entries.add(new ContainerImageEntryDto(
                    tag,
                    "sha256:" + Integer.toHexString(Objects.hash(service, tag)) + "a1b2c3d4e5f6",
                    "ghcr.io/enterprise-org/" + service + ":" + tag,
                    Instant.now().minus((long) (i * 3 + envIndex(env)) + 1, ChronoUnit.HOURS),
                    sha,
                    List.of("thabiso.m@enterprise.io", "devops-bot", "naledi.k@enterprise.io", "ci-runner")
                            .get(i % 4),
                    "https://github.com/enterprise-org/" + service + "/actions/runs/" + (48120 + i * 7 + envIndex(env)),
                    i == 0
            ));
        }
        return entries;
    }

    public Optional<ContainerImageEntryDto> latestRunning(String service, String env) {
        return imagesFor(service, env).stream().filter(ContainerImageEntryDto::currentlyRunning).findFirst()
                .or(() -> imagesFor(service, env).stream().findFirst());
    }

    public ServiceImageDashboardDto dashboard(RegisteredRepository repo, EnvironmentName environment) {
        String env = environment.getSlug();
        List<ContainerImageEntryDto> envImages = imagesFor(repo.getServiceName(), env);
        Optional<ContainerImageEntryDto> running = latestRunning(repo.getServiceName(), env);
        int idx = envIndex(env);
        boolean synced = !("prod".equals(env)) || idx > 0;

        return new ServiceImageDashboardDto(
                repo.getServiceName(),
                repo.getArchitectureType().name(),
                env,
                environment.isMockEnvironment(),
                running.isPresent(),
                running.map(img -> "Running " + img.tag() + " · deployed via ArgoCD")
                        .orElse("No image running — GitHub Actions has not published a build to this environment yet."),
                running.orElse(null),
                envImages.stream().limit(5).toList(),
                idx == 2 ? 4 : 2,
                running.isPresent() ? (idx == 3 ? 2 : 2) : 0,
                synced ? "Synced" : "OutOfSync",
                running.isPresent() ? "Healthy" : "Degraded"
        );
    }

    public List<ServiceImageDashboardDto> dashboards(EnvironmentName environment) {
        return repositoryDao.findAll().stream()
                .sorted(Comparator.comparing(RegisteredRepository::getServiceName))
                .map(repo -> dashboard(repo, environment))
                .toList();
    }

    public RollbackResultDto rollback(RegisteredRepository repo, EnvironmentName environment,
                                      String targetTag, String reason) {
        String env = environment.getSlug();
        Optional<ContainerImageEntryDto> current = latestRunning(repo.getServiceName(), env);
        String previousTag = current.map(ContainerImageEntryDto::tag).orElse("none");

        List<ContainerImageEntryDto> updated = new ArrayList<>();
        for (ContainerImageEntryDto entry : imagesFor(repo.getServiceName(), env)) {
            if (entry.tag().equals(targetTag)) {
                updated.add(new ContainerImageEntryDto(entry.tag(), entry.digest(), entry.fullImageRef(),
                        entry.pushedAt(), entry.gitCommitSha(), entry.author(), entry.workflowRunUrl(), true));
            } else if (entry.currentlyRunning()) {
                updated.add(new ContainerImageEntryDto(entry.tag(), entry.digest(), entry.fullImageRef(),
                        entry.pushedAt(), entry.gitCommitSha(), entry.author(), entry.workflowRunUrl(), false));
            } else {
                updated.add(entry);
            }
        }
        if (updated.stream().noneMatch(ContainerImageEntryDto::currentlyRunning)) {
            // Target tag was outside the top-5 window: surface it as the running image.
            updated.add(0, new ContainerImageEntryDto(targetTag, null,
                    "ghcr.io/enterprise-org/" + repo.getServiceName() + ":" + targetTag,
                    Instant.now(), null, "rollback", null, true));
        }
        images.put(key(repo.getServiceName(), env), updated.stream().limit(5).toList());

        String commitSha = Integer.toHexString(Objects.hash(repo.getServiceName(), env, targetTag, System.nanoTime()))
                + "c0ffee";
        String path = repo.getHelmValuesPathPattern().replace("{env}", env).replace("{environment}", env);

        return new RollbackResultDto(
                repo.getServiceName(),
                env,
                previousTag,
                targetTag,
                commitSha.substring(0, Math.min(12, commitSha.length())),
                path,
                "OutOfSync → sync requested",
                Instant.now()
        );
    }

    private void seedCertificates() {
        certificates.put("dev", List.of(cert("arn:aws:acm:af-south-1:114997845236:certificate/8f2c41de-dev",
                "*.dev.enterprise.io", List.of("*.dev.enterprise.io", "dev.enterprise.io"),
                "ISSUED", "dev", "k8s-devshared-1a2b3c4d5e.elb.af-south-1.amazonaws.com", 210)));
        certificates.put("dev-1", List.of(cert("arn:aws:acm:af-south-1:114997845236:certificate/91ab77fd-dev1",
                "*.dev-1.enterprise.io", List.of("*.dev-1.enterprise.io"),
                "PENDING_VALIDATION", "dev-1", null, 300)));
        certificates.put("dev-2", List.of(cert("arn:aws:acm:af-south-1:114997845236:certificate/74cd90ab-dev2",
                "*.dev-2.enterprise.io", List.of("*.dev-2.enterprise.io", "api.dev-2.enterprise.io"),
                "ISSUED", "dev-2", "k8s-dev2-shared-9f8e7d6c.elb.af-south-1.amazonaws.com", 180)));
        certificates.put("sit", List.of(cert("arn:aws:acm:af-south-1:114997845236:certificate/31ee08bc-sit",
                "*.sit.enterprise.io", List.of("*.sit.enterprise.io", "sit.enterprise.io"),
                "ISSUED", "sit", "k8s-sit-shared-1a2b.elb.af-south-1.amazonaws.com", 240)));
        certificates.put("uat", List.of(cert("arn:aws:acm:af-south-1:114997845236:certificate/55bc21aa-uat",
                "*.uat.enterprise.io", List.of("*.uat.enterprise.io", "uat.enterprise.io"),
                "ISSUED", "uat", "k8s-uat-shared-77ac.elb.af-south-1.amazonaws.com", 200)));
        certificates.put("hotfix", List.of(cert("arn:aws:acm:af-south-1:114997845236:certificate/ab7781cd-hotfix",
                "*.hotfix.enterprise.io", List.of("*.hotfix.enterprise.io"),
                "EXPIRED", "hotfix", "k8s-hotfix-shared-55aa.elb.af-south-1.amazonaws.com", -12)));
        certificates.put("prod", List.of(
                cert("arn:aws:acm:af-south-1:114997845236:certificate/1f0a9d33-prod",
                        "*.enterprise.io", List.of("*.enterprise.io", "enterprise.io"),
                        "ISSUED", "prod", "k8s-prodshop-0a1b2c3d.elb.af-south-1.amazonaws.com", 120),
                cert("arn:aws:acm:af-south-1:114997845236:certificate/2b9cab01-prod-api",
                        "api.enterprise.io", List.of("api.enterprise.io", "partner.enterprise.io"),
                        "ISSUED", "prod", "k8s-prodapi-4e5f6a7b.elb.af-south-1.amazonaws.com", 95)));
    }

    private AcmCertificateDto cert(String arn, String domain, List<String> sans, String status, String env,
                                   String alb, int daysUntilExpiry) {
        List<AcmDnsValidationRecord> records = new ArrayList<>();
        if (!"ISSUED".equals(status)) {
            records.add(new AcmDnsValidationRecord(domain,
                    "_" + Integer.toHexString(Math.abs(domain.hashCode())).substring(0, 20) + "." + domain + ".",
                    "CNAME",
                    "_" + Integer.toHexString(Math.abs((domain + "acm").hashCode())) + ".acm-validations.aws.",
                    "PENDING_VALIDATION".equals(status) ? "SUCCESS" : "FAILED"));
        }
        return new AcmCertificateDto(
                arn, domain, sans, status, env, alb,
                Instant.now().minus(200, ChronoUnit.DAYS),
                Instant.now().plus(daysUntilExpiry, ChronoUnit.DAYS),
                records
        );
    }

    public List<AcmCertificateDto> certificatesFor(String env) {
        return certificates.getOrDefault(env, List.of());
    }

    public AcmCertificateDto requestCertificate(AcmCertificateRequest request) {
        AcmCertificateDto created = new AcmCertificateDto(
                "arn:aws:acm:af-south-1:114997845236:certificate/" + UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                request.domainName(),
                request.subjectAlternativeNames() != null ? request.subjectAlternativeNames() : List.of(request.domainName()),
                "PENDING_VALIDATION",
                request.environment(),
                null,
                null,
                Instant.now().plus(365, ChronoUnit.DAYS),
                List.of(new AcmDnsValidationRecord(
                        request.domainName(),
                        "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "." + request.domainName() + ".",
                        "CNAME",
                        "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24) + ".acm-validations.aws.",
                        "PENDING_VALIDATION"))
        );
        List<AcmCertificateDto> existing = new ArrayList<>(certificatesFor(request.environment()));
        existing.add(0, created);
        certificates.put(request.environment(), existing);
        return created;
    }

    private void seedIngresses() {
        for (String env : concat(MOCK_ENVS, PROMOTION_ENVS)) {
            EnvironmentName environment = EnvironmentName.fromSlug(env);
            String domain = env.equals("prod") ? "enterprise.io" : env + ".enterprise.io";
            String scheme = env.equals("prod") || env.equals("uat") || env.equals("sit") ? "internet-facing" : "internal";
            ingresses.put(key("payments-api", env), ingressState("payments-api", environment, "payments." + domain,
                    "/api/v1/payments", "payments-api", "payments-api-" + env, scheme));
            ingresses.put(key("customer-portal", env), ingressState("customer-portal", environment,
                    "portal." + domain, "/", "customer-portal", "customer-portal-" + env, "internet-facing"));
            if (env.equals("dev") || env.equals("uat")) {
                ingresses.put(key("invoice-monolith", env), ingressState("invoice-monolith", environment,
                        "invoices." + domain, "/invoices", "invoice-monolith", "billing-" + env, scheme));
            }
        }
    }

    private List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private AlbIngressStateDto ingressState(String service, EnvironmentName environment, String host, String path,
                                            String group, String groupName, String scheme) {
        Map<String, String> annotations = new LinkedHashMap<>();
        annotations.put("alb.ingress.kubernetes.io/scheme", scheme);
        annotations.put("alb.ingress.kubernetes.io/target-type", "ip");
        annotations.put("alb.ingress.kubernetes.io/listen-ports", "[{\"HTTPS\":443},{\"HTTP\":80}]");
        annotations.put("alb.ingress.kubernetes.io/ssl-redirect", "443");
        annotations.put("alb.ingress.kubernetes.io/ssl-policy", "ELBSecurityPolicy-TLS13-1-2-2021-06");
        annotations.put("alb.ingress.kubernetes.io/group.name", groupName);
        annotations.putAll(actuatorHealthService.albHealthCheck("/actuator/health"));

        String arn = certificatesFor(environment.getSlug()).stream()
                .filter(c -> "ISSUED".equals(c.status()))
                .map(AcmCertificateDto::certificateArn)
                .findFirst()
                .orElse(null);
        if (arn != null) {
            annotations.put("alb.ingress.kubernetes.io/certificate-arn", arn);
        }

        RegisteredRepository repo = repositoryDao.findByServiceName(service).orElse(null);
        String helmPath = repo != null
                ? repo.getHelmValuesPathPattern().replace("{env}", environment.getSlug())
                : "helm/values-" + environment.getSlug() + ".yaml";

        return new AlbIngressStateDto(
                service,
                environment.getSlug(),
                true,
                "alb",
                host,
                path,
                "k8s-" + group.replace("-", "") + "-" + Math.abs(host.hashCode() % 1000000)
                        + ".elb.af-south-1.amazonaws.com",
                scheme,
                "ip",
                arn,
                "ELBSecurityPolicy-TLS13-1-2-2021-06",
                groupName,
                "/actuator/health",
                annotations,
                helmPath,
                buildHelmYaml(service, environment, host, path, arn, annotations,
                        latestRunning(service, environment.getSlug()).map(ContainerImageEntryDto::tag).orElse(""))
        );
    }

    public Optional<AlbIngressStateDto> ingressFor(String service, String env) {
        if ("dev-3".equals(env) && "orders-api".equals(service)) {
            return Optional.empty();
        }
        return Optional.ofNullable(ingresses.get(key(service, env)));
    }

    public List<AlbIngressStateDto> ingressesFor(String env) {
        List<AlbIngressStateDto> result = new ArrayList<>();
        for (RegisteredRepository repo : repositoryDao.findAll()) {
            ingressFor(repo.getServiceName(), env).ifPresent(result::add);
        }
        result.sort(Comparator.comparing(AlbIngressStateDto::serviceName));
        return result;
    }

    public AlbIngressStateDto upsertIngress(RegisteredRepository repo, EnvironmentName environment,
                                            AlbIngressConfigRequest request) {
        Map<String, String> annotations = new LinkedHashMap<>();
        annotations.put("alb.ingress.kubernetes.io/scheme",
                request.scheme() != null && !request.scheme().isBlank() ? request.scheme() : "internet-facing");
        annotations.put("alb.ingress.kubernetes.io/target-type",
                request.targetType() != null && !request.targetType().isBlank() ? request.targetType() : "ip");
        annotations.put("alb.ingress.kubernetes.io/listen-ports", "[{\"HTTPS\":443},{\"HTTP\":80}]");
        annotations.put("alb.ingress.kubernetes.io/ssl-redirect", "443");
        annotations.put("alb.ingress.kubernetes.io/ssl-policy", request.sslPolicy() != null
                ? request.sslPolicy() : "ELBSecurityPolicy-TLS13-1-2-2021-06");
        if (request.groupName() != null && !request.groupName().isBlank()) {
            annotations.put("alb.ingress.kubernetes.io/group.name", request.groupName());
        }
        annotations.putAll(actuatorHealthService.albHealthCheck(
                request.healthcheckPath() != null ? request.healthcheckPath() : repo.getHealthCheckPath()));
        if (request.certificateArn() != null && !request.certificateArn().isBlank()) {
            annotations.put("alb.ingress.kubernetes.io/certificate-arn", request.certificateArn());
        }

        String helmPath = repo.getHelmValuesPathPattern().replace("{env}", environment.getSlug());
        String resolvedHealthPath = actuatorHealthService.normalizePath(
                request.healthcheckPath() != null ? request.healthcheckPath() : repo.getHealthCheckPath());
        AlbIngressStateDto state = new AlbIngressStateDto(
                repo.getServiceName(),
                environment.getSlug(),
                true,
                "alb",
                request.host(),
                request.path() != null ? request.path() : "/",
                "k8s-" + request.host().replace(".", "") + "-" + Math.abs(request.host().hashCode() % 1000000)
                        + ".elb.af-south-1.amazonaws.com",
                annotations.get("alb.ingress.kubernetes.io/scheme"),
                annotations.get("alb.ingress.kubernetes.io/target-type"),
                request.certificateArn(),
                annotations.get("alb.ingress.kubernetes.io/ssl-policy"),
                request.groupName(),
                resolvedHealthPath,
                annotations,
                helmPath,
                buildHelmYaml(repo.getServiceName(), environment, request.host(), request.path(),
                        request.certificateArn(), annotations,
                        latestRunning(repo.getServiceName(), environment.getSlug())
                                .map(ContainerImageEntryDto::tag).orElse(""))
        );
        ingresses.put(key(repo.getServiceName(), environment.getSlug()), state);
        return state;
    }

    public void deleteIngress(String service, String env) {
        ingresses.remove(key(service, env));
    }

    public HelmValuesInspectDto helmValues(RegisteredRepository repo, EnvironmentName environment) {
        String env = environment.getSlug();
        Optional<AlbIngressStateDto> ingress = ingressFor(repo.getServiceName(), env);
        String tag = latestRunning(repo.getServiceName(), env).map(ContainerImageEntryDto::tag).orElse("");
        String path = repo.getHelmValuesPathPattern().replace("{env}", env).replace("{environment}", env);

        String yaml = ingress
                .map(i -> buildHelmYaml(repo.getServiceName(), environment, i.host(), i.path(),
                        i.certificateArn(), i.annotations(), tag))
                .orElseGet(() -> buildHelmYaml(repo.getServiceName(), environment, null, null, null,
                        Map.of(), tag));

        return new HelmValuesInspectDto(
                repo.getServiceName(),
                repo.getArchitectureType().name(),
                env,
                path,
                repo.getDefaultBranch(),
                yaml,
                repo.getGhcrImageName(),
                tag,
                ingress.isPresent(),
                ingress.map(AlbIngressStateDto::host).orElse(null),
                ingress.map(AlbIngressStateDto::certificateArn).orElse(null)
        );
    }

    private String buildHelmYaml(String service, EnvironmentName environment, String host, String path,
                                 String certificateArn, Map<String, String> annotations, String tag) {
        String env = environment.getSlug();
        StringBuilder sb = new StringBuilder();
        sb.append("# values-").append(env).append(".yaml — ").append(service)
                .append(" (").append(environment.name()).append(")\n");
        sb.append("# Managed through the EKS DevOps Portal. ArgoCD watches this file.\n");
        sb.append("replicaCount: ").append(environment.isMockEnvironment() ? 2 : 4).append("\n\n");
        sb.append("image:\n");
        sb.append("  repository: ghcr.io/enterprise-org/").append(service).append("\n");
        sb.append("  tag: \"").append(tag).append("\"\n");
        sb.append("  pullPolicy: IfNotPresent\n\n");
        sb.append("imagePullSecrets:\n  - name: ghcr-pull-secret\n\n");
        sb.append("service:\n  type: ClusterIP\n  port: 80\n\n");
        sb.append("resources:\n");
        sb.append("  requests:\n    cpu: 100m\n    memory: 256Mi\n");
        sb.append("  limits:\n    cpu: 500m\n    memory: 512Mi\n\n");
        sb.append("ingress:\n");
        if (host == null) {
            sb.append("  enabled: false\n");
            sb.append("  className: alb\n");
            sb.append("  annotations: {}\n");
            sb.append("  hosts: []\n");
        } else {
            sb.append("  enabled: true\n");
            sb.append("  className: alb\n");
            sb.append("  annotations:\n");
            annotations.forEach((k, v) -> sb.append("    ").append(k).append(": \"").append(v).append("\"\n"));
            sb.append("  hosts:\n");
            sb.append("    - host: ").append(host).append("\n");
            sb.append("      paths:\n");
            sb.append("        - path: ").append(path != null ? path : "/").append("\n");
            sb.append("          pathType: Prefix\n");
            sb.append("  tls:\n");
            sb.append("    - hosts:\n        - ").append(host).append("\n");
            sb.append("      secretName: ").append(host.replace(".", "-")).append("-tls\n");
            if (certificateArn != null) {
                sb.append("  certificateArn: ").append(certificateArn).append("\n");
            }
        }
        sb.append("\nenv:\n  SPRING_PROFILES_ACTIVE: ").append(env).append("\n");
        sb.append("  LOG_LEVEL: ").append(environment.isMockEnvironment() ? "DEBUG" : "INFO").append("\n");
        sb.append("\nenvironment: ").append(env).append("\n");
        sb.append("namespace: ").append(environment.getDefaultNamespace()).append("\n");
        sb.append("cluster: ").append(environment.getEksCluster()).append("\n");
        return sb.toString();
    }

    public ActuatorHealthDto demoHealth(RegisteredRepository repo, EnvironmentName environment, String overridePath) {
        String healthPath = actuatorHealthService.normalizePath(
                overridePath != null && !overridePath.isBlank() ? overridePath : repo.getHealthCheckPath());
        boolean up = !hasNoImage(repo.getServiceName(), environment.getSlug());
        int port = repo.getServicePort() != null ? repo.getServicePort() : 8080;
        String url = "http://" + repo.getServiceName() + "." + environment.getDefaultNamespace()
                + ".svc.cluster.local:" + port + healthPath;
        int latency = 9 + Math.abs((repo.getServiceName() + environment.getSlug()).hashCode() % 48);

        String detail = up
                ? "{\"status\":\"UP\",\"components\":{\"db\":{\"status\":\"UP\"},"
                        + "\"diskSpace\":{\"status\":\"UP\"},\"ping\":{\"status\":\"UP\"},"
                        + "\"readinessState\":{\"status\":\"UP\"}}}"
                : "No ready endpoints — the deployment has no running pods, so the ALB target group would be marked unhealthy.";

        return new ActuatorHealthDto(
                repo.getServiceName(),
                environment.getSlug(),
                url,
                healthPath,
                up ? 200 : 0,
                up ? "UP" : "UNREACHABLE",
                up ? latency : 3000,
                up,
                Instant.now().toString(),
                detail,
                actuatorHealthService.albHealthCheck(healthPath)
        );
    }

    public List<EksClusterDto> demoClusters() {
        return List.of(
                new EksClusterDto("eks-dev-sandbox", "1.31", "ACTIVE",
                        "https://B1C2D3E4F5.gr7.af-south-1.eks.amazonaws.com", "arn:aws:eks:af-south-1:114997845236:cluster/eks-dev-sandbox", "eks.12"),
                new EksClusterDto("eks-nonprod-cluster", "1.30", "ACTIVE",
                        "https://A9B8C7D6E5.gr7.af-south-1.eks.amazonaws.com", "arn:aws:eks:af-south-1:114997845236:cluster/eks-nonprod-cluster", "eks.11"),
                new EksClusterDto("eks-preprod-cluster", "1.30", "ACTIVE",
                        "https://F1E2D3C4B5.gr7.af-south-1.eks.amazonaws.com", "arn:aws:eks:af-south-1:114997845236:cluster/eks-preprod-cluster", "eks.11"),
                new EksClusterDto("eks-prod-cluster", "1.29", "ACTIVE",
                        "https://Z9Y8X7W6V5.gr7.af-south-1.eks.amazonaws.com", "arn:aws:eks:af-south-1:114997845236:cluster/eks-prod-cluster", "eks.10")
        );
    }

    public List<PipelineStatusDto> pipelines(String env) {
        List<PipelineStatusDto> result = new ArrayList<>();
        int i = 0;
        for (RegisteredRepository repo : repositoryDao.findAll().stream()
                .sorted(Comparator.comparing(RegisteredRepository::getServiceName)).toList()) {
            String conclusion = (i % 5 == 2) ? "failure" : "success";
            String sync = (i % 4 == 1) ? "OutOfSync" : "Synced";
            result.add(new PipelineStatusDto(
                    repo.getServiceName(),
                    "build-and-deploy.yml",
                    "main",
                    Integer.toHexString(Math.abs((repo.getServiceName() + env).hashCode())) + "9f3c",
                    conclusion.equals("success") ? "completed" : "in_progress",
                    conclusion,
                    repo.getArgoAppPrefix() + "-" + env,
                    sync,
                    conclusion.equals("success") ? "Healthy" : "Progressing",
                    Instant.now().minus(i * 37L + 5, ChronoUnit.MINUTES),
                    "https://github.com/enterprise-org/" + repo.getServiceName() + "/actions"
            ));
            i++;
        }
        return result;
    }
}
