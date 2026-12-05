-- Images live in JFrog Artifactory, not GHCR: the column holds a generic container repository
-- reference (e.g. jfrog.example.com/docker-local/payments-api), never a registry package name.
ALTER TABLE registered_repositories RENAME COLUMN ghcr_image_name TO image_repository;

COMMENT ON COLUMN registered_repositories.image_repository IS
    'Container image repository the pipeline pushes to (e.g. jfrog.example.com/docker-local/payments-api).';
