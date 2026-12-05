package com.devops.eksportal.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "registered_repositories")
public class RegisteredRepository {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false, unique = true)
    private String serviceName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ServiceArchitectureType architectureType;

    @Column(nullable = false)
    private String githubRepoUrl;

    @Column(nullable = false)
    private String defaultBranch = "main";

    /**
     * Configurable path pattern inside the repo, e.g. "helm/values-{env}.yaml" or "deploy/charts/monolith/values-{env}.yaml"
     */
    @Column(nullable = false)
    private String helmValuesPathPattern = "helm/values-{env}.yaml";

    /**
     * Container repository the pipeline pushes to, e.g. {@code jfrog.example.com/docker-local/payments-api}.
     * The registry itself is never queried: image history comes from EKS deployment revisions.
     */
    @Column(nullable = false)
    private String imageRepository;

    @Column(nullable = false)
    private String argoAppPrefix;

    private String teamOwner;
    private Integer servicePort = 8080;
    private String healthCheckPath = "/actuator/health";
    private Instant registeredAt = Instant.now();

    public RegisteredRepository() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getServiceName() { return serviceName; }
    public void setServiceName(String serviceName) { this.serviceName = serviceName; }

    public ServiceArchitectureType getArchitectureType() { return architectureType; }
    public void setArchitectureType(ServiceArchitectureType architectureType) { this.architectureType = architectureType; }

    public String getGithubRepoUrl() { return githubRepoUrl; }
    public void setGithubRepoUrl(String githubRepoUrl) { this.githubRepoUrl = githubRepoUrl; }

    public String getDefaultBranch() { return defaultBranch; }
    public void setDefaultBranch(String defaultBranch) { this.defaultBranch = defaultBranch; }

    public String getHelmValuesPathPattern() { return helmValuesPathPattern; }
    public void setHelmValuesPathPattern(String helmValuesPathPattern) { this.helmValuesPathPattern = helmValuesPathPattern; }

    public String getImageRepository() { return imageRepository; }
    public void setImageRepository(String imageRepository) { this.imageRepository = imageRepository; }

    public String getArgoAppPrefix() { return argoAppPrefix; }
    public void setArgoAppPrefix(String argoAppPrefix) { this.argoAppPrefix = argoAppPrefix; }

    public String getTeamOwner() { return teamOwner; }
    public void setTeamOwner(String teamOwner) { this.teamOwner = teamOwner; }

    public Integer getServicePort() { return servicePort; }
    public void setServicePort(Integer servicePort) { this.servicePort = servicePort; }

    public String getHealthCheckPath() { return healthCheckPath; }
    public void setHealthCheckPath(String healthCheckPath) { this.healthCheckPath = healthCheckPath; }

    public Instant getRegisteredAt() { return registeredAt; }
    public void setRegisteredAt(Instant registeredAt) { this.registeredAt = registeredAt; }
}
