package com.devops.eksportal.model;

public enum EnvironmentName {
    DEV("dev", true, "eks-dev-sandbox", "dev-ns"),
    DEV_1("dev-1", true, "eks-dev-sandbox", "dev-1-ns"),
    DEV_2("dev-2", true, "eks-dev-sandbox", "dev-2-ns"),
    DEV_3("dev-3", true, "eks-dev-sandbox", "dev-3-ns"),
    SIT("sit", false, "eks-nonprod-cluster", "sit-ns"),
    UAT("uat", false, "eks-nonprod-cluster", "uat-ns"),
    HOTFIX("hotfix", false, "eks-preprod-cluster", "hotfix-ns"),
    PROD("prod", false, "eks-prod-cluster", "prod-ns");

    private final String slug;
    private final boolean sandboxEnvironment;
    private final String eksCluster;
    private final String defaultNamespace;

    EnvironmentName(String slug, boolean sandboxEnvironment, String eksCluster, String defaultNamespace) {
        this.slug = slug;
        this.sandboxEnvironment = sandboxEnvironment;
        this.eksCluster = eksCluster;
        this.defaultNamespace = defaultNamespace;
    }

    public String getSlug() {
        return slug;
    }

    /** True for the four dev sandbox environments on {@code eks-dev-sandbox}. */
    public boolean isSandboxEnvironment() {
        return sandboxEnvironment;
    }

    public String getEksCluster() {
        return eksCluster;
    }

    public String getDefaultNamespace() {
        return defaultNamespace;
    }

    public static EnvironmentName fromSlug(String slug) {
        for (EnvironmentName env : values()) {
            if (env.slug.equalsIgnoreCase(slug) || env.name().equalsIgnoreCase(slug)) {
                return env;
            }
        }
        throw new IllegalArgumentException("Unsupported environment: " + slug);
    }
}
