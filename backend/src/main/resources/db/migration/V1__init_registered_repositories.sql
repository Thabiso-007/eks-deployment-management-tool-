-- EKS DevOps Portal — baseline schema (PostgreSQL 14+)
-- Managed by Flyway. Never edit an applied migration; add V{n}__*.sql instead.

CREATE TABLE IF NOT EXISTS registered_repositories (
    id                        VARCHAR(36)  PRIMARY KEY,
    service_name              VARCHAR(255) NOT NULL UNIQUE,
    architecture_type         VARCHAR(32)  NOT NULL,
    github_repo_url           VARCHAR(512) NOT NULL,
    default_branch            VARCHAR(128) NOT NULL DEFAULT 'main',
    helm_values_path_pattern  VARCHAR(512) NOT NULL DEFAULT 'helm/values-{env}.yaml',
    ghcr_image_name           VARCHAR(512) NOT NULL,
    argo_app_prefix           VARCHAR(255) NOT NULL,
    team_owner                VARCHAR(255),
    service_port              INTEGER      NOT NULL DEFAULT 8080,
    health_check_path         VARCHAR(255) NOT NULL DEFAULT '/actuator/health',
    registered_at             TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_registered_repositories_arch
    ON registered_repositories (architecture_type);

COMMENT ON TABLE registered_repositories IS
    'Microservices, Angular frontends and monoliths onboarded into the portal with their Helm values path pattern.';
COMMENT ON COLUMN registered_repositories.health_check_path IS
    'Spring Boot Actuator health endpoint used as the ALB target group health check for every ingress.';
