# EKS Deployment Management Portal

A DevOps control plane for **AWS EKS** that lets developers manage **ALB ingress**, **ACM certificates**,
**container image history (last 5 builds)** and **one-click rollbacks** — without touching `kubectl`.
Every change is written into the **per-environment Helm values file** that **ArgoCD** deploys, so Git stays the
single source of truth.

- **Backend:** Spring Boot 3.4 · Java 21 · AWS SDK v2 (ACM, EKS, Route 53, STS) · Fabric8 Kubernetes client · PostgreSQL + Flyway · Lombok (`@Slf4j`)
- **Frontend:** Angular 21 (standalone components, signals, zoneless) · red & white engineering console theme
- **API contract:** OpenAPI 3 + Swagger UI (springdoc) at `/v3/api-docs` and `/swagger-ui.html`
- **Delivery:** GitHub Actions → JFrog Artifactory → Helm values commit → ArgoCD → EKS
- **Ingress:** AWS Load Balancer Controller (ALB) annotations, TLS from AWS Certificate Manager

---

## 1. What the portal does

| Capability | Where | What happens |
|---|---|---|
| **Show the latest running image** | Overview, Services, Service detail | Reads the live EKS deployment/pods through the Kubernetes API — not just the Helm intent, so drift is visible |
| **Five-image history** | Service detail → Images & rollback | The five most recent rollout images, reconstructed from EKS deployment revisions — tag, digest, commit parsed from the tag, deploy time, no registry credentials |
| **Empty state** | Anywhere an image is missing | “No image running in this environment yet.” — no rollout, so no history is invented |
| **Rollback** | Service card / image table | Rewrites `image.tag` in the environment's values file, commits to GitHub, optionally triggers ArgoCD sync |
| **ALB ingress editor** | Service detail → ALB ingress | Generates `alb.ingress.kubernetes.io/*` annotations, host/path rules and TLS block into Helm values |
| **ACM certificates** | Ingress & TLS, Service detail | Requests DNS-validated certificates, shows the CNAME validation records, injects the ARN into the ingress values |
| **Register repositories** | Repositories | Microservices, Angular frontends **and monoliths** — GitHub URL + a path pattern with `{service}` and `{env}` (default `.sub/nucleus/{service}/charts/values-{env}.yaml`) |
| **Actuator health per ingress** | Ingress & TLS, Service detail | Probes `/actuator/health` (liveness/readiness presets) in-cluster and writes the same path + thresholds into the ALB target-group annotations |
| **Environments** | Top bar / Environments | `dev`, `dev-1`, `dev-2`, `dev-3` (mock) · `sit`, `uat`, `hotfix`, `prod` (promotion) |
| **Delivery board** | Delivery | GitHub Actions workflow runs + ArgoCD sync/health per application |
| **API reference** | Sidebar → API reference | Generated OpenAPI 3 spec and interactive Swagger UI (springdoc) |

### Environment matrix

| Environment | Kind | EKS cluster | Namespace | AWS account | Values file |
|---|---|---|---|---|---|
| dev | mock | `eks-dev-sandbox` | `dev-ns` | `nonprod` | `values-dev.yaml` |
| dev-1 | mock | `eks-dev-sandbox` | `dev-1-ns` | `nonprod` | `values-dev-1.yaml` |
| dev-2 | mock | `eks-dev-sandbox` | `dev-2-ns` | `nonprod` | `values-dev-2.yaml` |
| dev-3 | mock | `eks-dev-sandbox` | `dev-3-ns` | `nonprod` | `values-dev-3.yaml` |
| sit | promotion | `eks-nonprod-cluster` | `sit-ns` | `nonprod` | `values-sit.yaml` |
| uat | promotion | `eks-nonprod-cluster` | `uat-ns` | `nonprod` | `values-uat.yaml` |
| hotfix | promotion | `eks-preprod-cluster` | `hotfix-ns` | `nonprod` | `values-hotfix.yaml` |
| prod | promotion | `eks-prod-cluster` | `prod-ns` | **`prod`** | `values-prod.yaml` |

The catalogue is code — add an entry in `backend/.../model/EnvironmentName.java` and it appears in the API and the UI.

### AWS accounts

dev, dev-1, dev-2, dev-3, sit, uat and hotfix live in the **non-production AWS account**; production lives in
**its own account**. Everything the portal touches with the AWS SDK is account-scoped — an ACM certificate, its
Route 53 validation zone and the EKS control plane all belong to one account — so the portal never assumes a single
"global" AWS view:

| Layer | Behaviour |
|---|---|
| Portal identity | Runs in the platform account with IRSA (its own credentials) |
| Cross-account access | Assumes `AWS_NONPROD_ROLE_ARN` / `AWS_PROD_ROLE_ARN`; sessions refresh automatically |
| `AwsAccountCatalog` | The one place environment → account is resolved; `GET /api/environments` exposes the account id, label and region |
| `AwsClientFactory` | Vends ACM / Route 53 / EKS clients per account, cached so a page load does not rebuild SDK clients |
| Certificates | `GET /api/certificates?environment=prod` lists the **prod** account's certificates; a request is issued in that account |
| Route 53 | The validation CNAME is written to the same account as the certificate |
| EKS inventory | One `ListClusters`/`DescribeCluster` sweep per account; each cluster is labelled with its account |

Configuration (`application.yml`, overridable by the variables in brackets):

```yaml
devops:
  aws:
    region: af-south-1                    # [AWS_REGION]
    portal-account-id: ""                 # [AWS_ACCOUNT_ID]
    assume-role-session-minutes: 50       # [AWS_ASSUME_ROLE_MINUTES]
    accounts:
      nonprod:
        account-id: ""                    # [AWS_NONPROD_ACCOUNT_ID]
        role-arn: ""                      # [AWS_NONPROD_ROLE_ARN]
      prod:
        account-id: ""                    # [AWS_PROD_ACCOUNT_ID]
        role-arn: ""                      # [AWS_PROD_ROLE_ARN]
    environment-accounts:
      dev: nonprod
      dev-1: nonprod
      dev-2: nonprod
      dev-3: nonprod
      sit: nonprod
      uat: nonprod
      hotfix: nonprod
      prod: prod
```

An environment that is not mapped — or an empty account/role — falls back to the portal's own credentials, so a
single-account install still works unchanged. To split an environment onto its own account later, add an `accounts`
entry and point `environment-accounts` at it; no code changes.

The role the portal assumes needs, at minimum:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": ["acm:ListCertificates", "acm:DescribeCertificate", "acm:RequestCertificate"], "Resource": "*" },
    { "Effect": "Allow", "Action": ["route53:ListHostedZones", "route53:ChangeResourceRecordSets"], "Resource": "*" },
    { "Effect": "Allow", "Action": ["eks:ListClusters", "eks:DescribeCluster"], "Resource": "*" }
  ]
}
```

Read access to Kubernetes stays where it already was: `KubernetesClientProvider` uses the pod's service account in
the cluster and a kubeconfig context locally. For a per-account laptop setup, create one context per account with
`aws eks update-kubeconfig --name <cluster> --role-arn <role> --alias <account>/<cluster>`; the provider matches the
context by cluster name.

---

## 2. Architecture

```
 ┌──────────────────────────────┐        ┌──────────────────────────────────────────┐
 │  Angular 21 portal (SPA)     │  /api  │  Spring Boot 3 / Java 21                 │
 │  • environment switcher      ├───────►│  • ServiceImageController (EKS)          │
 │  • image history & rollback  │        │  • IngressController (ALB annotations)   │
 │  • ALB ingress editor        │        │  • CertificateController (ACM + Route53) │
 │  • ACM certificate requests  │        │  • RepositoryController (values pattern) │
 └──────────────────────────────┘        └───────┬───────────────┬──────────────┬───┘
                                                 │               │              │
                              AWS SDK v2         │   Kubernetes  │   REST       │
                        ┌────────────────────────┘    API        │              │
                        ▼                             ▼           ▼              ▼
              ┌───────────────────┐        ┌────────────────┐ ┌──────────┐ ┌───────────┐
              │ ACM  ·  Route 53  │        │  EKS clusters  │ │  GitHub  │ │  ArgoCD   │
              │  (TLS certs)      │        │  deployments   │ │ (values, │ │  (sync)   │
              └───────────────────┘        │  pods, ingresses│ │  actions)│ └───────────┘
                                           └────────────────┘ └──────────┘
                                                                     │
                                    GitHub Actions ──► JFrog ──┘
```

**Golden rule:** the portal never applies manifests. It commits to the environment values file; ArgoCD is the only
deployer. That keeps every ingress, certificate and rollback auditable in Git history.

---

## 3. Running it

The backend has **no demo/simulation mode**: every screen reads the real cluster through the
Kubernetes API, ACM through the AWS SDK, and images/values through GitHub. Docker is only used to
build the images that are deployed to EKS — local development runs natively.

### Option A — full stack against a real EKS cluster (no Docker)

```bash
# 1. Credentials for the clusters you want to inspect (adds one context per cluster)
aws eks update-kubeconfig --name eks-dev-sandbox      --region af-south-1 --alias dev-sandbox
aws eks update-kubeconfig --name eks-nonprod-cluster  --region af-south-1 --alias nonprod
aws eks update-kubeconfig --name eks-preprod-cluster  --region af-south-1 --alias preprod
aws eks update-kubeconfig --name eks-prod-cluster     --region af-south-1 --alias prod

# 2. PostgreSQL (local install or a dev RDS instance)
createdb eksportal
psql -c "CREATE USER eksportal WITH PASSWORD 'eksportal';"
psql -c "GRANT ALL PRIVILEGES ON DATABASE eksportal TO eksportal;"

# 3. Backend (JDK 21 + Maven) — Flyway creates the schema on first start
cd backend
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/eksportal
export SPRING_DATASOURCE_USERNAME=eksportal
export SPRING_DATASOURCE_PASSWORD=eksportal
export EKS_KUBECONFIG_PATH=~/.kube/config     # ← local Kubernetes access
export GITHUB_TOKEN=ghp_xxx                   # repo (contents:write), actions:read
mvn spring-boot:run                           # http://localhost:8080

# 4. Frontend (proxies /api to 8080 when the proxy target is switched)
cd frontend
npm install
npm start                                     # http://localhost:4200
```

### Option B — Angular only, against the preview harness

`mock-api/server.js` is a zero-dependency static harness that mirrors the REST contract so the UI
can be opened in a browser without Java, AWS or PostgreSQL. It is **not** an application mode and is
never used by the Spring Boot backend.

```bash
node mock-api/server.js    # terminal 1 — http://localhost:8090
cd frontend && npm start   # terminal 2 — http://localhost:4200 (proxy.conf.json → 8090)
```

### Kubernetes access: kubeconfig vs in-cluster

| Setting | Local development | Deployed in EKS |
|---|---|---|
| `EKS_IN_CLUSTER` | `false` | `true` (Helm chart sets it) |
| `EKS_KUBECONFIG_PATH` | `~/.kube/config` (or any file) | empty — the pod service account (IRSA) is used |
| `EKS_KUBECONFIG_CONTEXT` | optional pin to one context | empty |

A kubeconfig written by `aws eks update-kubeconfig` authenticates through an `exec` credential
plugin (`aws eks get-token`), so the **AWS CLI must be installed** on the machine running the
backend. `~` in `EKS_KUBECONFIG_PATH` is expanded, and a path without a kubeconfig falls back to the
normal `KUBECONFIG` / `~/.kube/config` lookup (and finally to the service account).

With a kubeconfig in use the portal resolves **one context per environment**: an exact context name,
an alias such as `dev-sandbox/eks-dev-sandbox`, or the stock
`arn:aws:eks:af-south-1:123456789012:cluster/eks-dev-sandbox` name all match the environment's
cluster. Environments with no matching context fall back to the kubeconfig's current context, and
`EKS_KUBECONFIG_CONTEXT` pins all of them to a single context. The resolved mode is visible in
`GET /api/portal/config` and as the chip in the sidebar (`kubeconfig` vs `in-cluster`).

```bash
# verify what the portal resolved
curl -s localhost:8080/api/portal/config | jq .clusterAccess
{
  "mode": "kubeconfig",
  "kubeconfigPath": "/home/dev/.kube/config",
  "pinnedContext": "",
  "contexts": ["dev-sandbox/eks-dev-sandbox", "nonprod/eks-nonprod-cluster", "prod/eks-prod-cluster"]
}
```

The Actuator health probe targets `service.namespace.svc.cluster.local`, which only resolves inside
the cluster — locally use the live image/ingress views and the values diff, or
`kubectl port-forward -n dev-ns svc/payments-api 8080:8080` and probe `localhost:8080/actuator/health`.

### Production-only environment variables

```bash
export AWS_REGION=af-south-1
export GITHUB_TOKEN=ghp_xxx              # repo (contents:write), actions:read
export GITHUB_ORG=enterprise-org
export ARGOCD_SERVER_URL=https://argocd.internal.enterprise.io
export ARGOCD_AUTH_TOKEN=...
export SPRING_DATASOURCE_URL=jdbc:postgresql://...
```

---

## 4. API reference

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/portal/config` | Region, cluster and Kubernetes access mode (kubeconfig/in-cluster) |
| GET | `/api/environments` | Environment catalogue |
| GET | `/api/services?environment=dev` | Service dashboards (running image, 5-image history, Argo state) |
| GET | `/api/services/{service}?environment=dev` | Single service dashboard |
| GET | `/api/services/{service}/images?environment=dev` | Last 5 images the environment has run (EKS revisions) |
| GET | `/api/services/{service}/health?environment=dev&healthPath=/actuator/health` | Actuator probe + ALB target-group verdict |
| POST | `/api/services/rollback` | `{serviceName, environment, targetImageTag, reason, triggerArgoSync}` |
| GET | `/api/repositories` | Registered repos (microservice/frontend/monolith) |
| POST | `/api/repositories` | Register repo + Helm values path pattern |
| DELETE | `/api/repositories/{id}` | Remove repo |
| GET | `/api/repositories/{service}/helm-values?environment=dev` | Resolved path + raw YAML |
| GET | `/api/ingress?environment=dev` | ALB ingresses read from the Kubernetes API |
| PUT | `/api/ingress/{service}` | Write ALB annotations/hosts/TLS into values |
| DELETE | `/api/ingress/{service}?environment=dev` | Set `ingress.enabled=false` in values |
| GET | `/api/certificates?environment=dev` | ACM certificates + DNS validation records |
| POST | `/api/certificates` | Request DNS-validated certificate |
| GET | `/api/pipelines?environment=dev` | GitHub Actions runs + ArgoCD status |
| GET | `/api/eks/clusters` | EKS control planes (AWS EKS API): version, status, endpoint |

Errors use RFC 7807 `ProblemDetail` (`title`, `detail`, `status`).

### 4.1 OpenAPI 3 & Swagger UI

The contract is generated from the controllers with **springdoc-openapi 2.8** — no hand-maintained spec:

| Endpoint | Purpose |
|---|---|
| `/v3/api-docs` | OpenAPI 3 JSON (also consumed by the sidebar “API reference” link) |
| `/swagger-ui.html` | Interactive Swagger UI (try-it-out enabled, request duration displayed) |

What is documented:

- **Tags** per area: Environments, Services, Ingress, Certificates, Repositories, Delivery, Clusters, Portal.
- **Operation summaries/descriptions** explaining the GitOps behaviour (e.g. rollback rewrites `image.tag` and triggers ArgoCD).
- **Parameter docs** for `environment` (dev · dev-1 · dev-2 · dev-3 · sit · uat · hotfix · prod), `serviceName` and `healthPath`.
- **Operational headers** on every operation: `X-Actor` (developer identity for the AUDIT log) and `X-Request-Id` (correlation), declared as an API-key security scheme.
- **Servers**: current host plus `http://localhost:8080` for local runs.

Expose/disable it explicitly:

```bash
SPRINGDOC_ENABLED=true     # default outside prod
SPRINGDOC_ENABLED=false    # prod profile default — enable only behind SSO
```

The Angular dev proxy and the frontend nginx config forward `/swagger-ui` and `/v3/api-docs` to the backend, so the
sidebar link works in deployed environments. Export the spec for clients or SDK generation with:

```bash
curl -s http://localhost:8080/v3/api-docs | jq . > docs/openapi.json
```

> In the Angular preview harness (`mock-api/server.js`) `/swagger-ui/index.html` renders a static reference of the same routes, and
> `/v3/api-docs` returns a minimal matching spec, so the docs link never 404s.

### Configuration reference

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/eksportal` | PostgreSQL / RDS endpoint |
| `SPRING_DATASOURCE_USERNAME` / `_PASSWORD` | `eksportal` | DB credentials (use a secret in EKS) |
| `FLYWAY_ENABLED` | `true` | Run schema migrations on start |
| `DB_POOL_SIZE` | `10` | Hikari maximum pool size |
| `EKS_IN_CLUSTER` | `false` | `true` in the cluster (IRSA service account) |
| `EKS_KUBECONFIG_PATH` | — | Local development: kubeconfig file (`~` expanded) |
| `EKS_KUBECONFIG_CONTEXT` | — | Optional: pin all environments to one kubeconfig context |
| `ACTUATOR_HEALTH_PATH` | `/actuator/health` | Default ALB health check path |
| `HEALTH_CONNECT_TIMEOUT_MS` / `HEALTH_REQUEST_TIMEOUT_MS` | `3000` / `4000` | Actuator probe timeouts |
| `LOG_LEVEL_APP` | `INFO` | Application log level |
| `GITHUB_TOKEN` / `GITHUB_ORG` | — | Values-file commits + workflow runs |
| `ARGOCD_SERVER_URL` / `ARGOCD_AUTH_TOKEN` | — | Sync triggers and status |
| `SPRINGDOC_ENABLED` | `true` (sandbox/dev), `false` (prod profile) | OpenAPI spec + Swagger UI |
| `AWS_REGION` | `af-south-1` | ACM/EKS/Route 53 region |

---

## 5. The Helm values contract

Any repository — microservice, frontend or monolith — is registered with a path pattern. Two placeholders are
expanded:

| Placeholder | Expands to |
|---|---|
| `{service}` | the registered service name (e.g. `payments-api`) |
| `{env}` / `{environment}` | the environment slug (e.g. `dev-2`, `uat`, `prod`) |

Our microservice charts live under `.sub/nucleus/<microservice>/charts`, so the default pattern is
`.sub/nucleus/{service}/charts/values-{env}.yaml`:

```
.sub/nucleus/{service}/charts/values-{env}.yaml   → .sub/nucleus/payments-api/charts/values-dev-2.yaml
charts/{service}/values-{env}.yaml                → charts/orders-api/values-prod.yaml
deploy/helm/values-{env}.yaml                     → frontend, deploy/helm/values-uat.yaml
deploy/legacy/values-{env}.yaml                   → monolith, same contract
```

The Repositories page shows the resolved path for each environment as you type, and every screen that reads or
writes values (image history, ingress, certificates, rollback) resolves the same pattern.

The portal reads and rewrites only these keys (the repository points at JFrog Artifactory):

```yaml
image:
  repository: jfrog.example.com/docker-local/payments-api
  tag: "2.14.3"                # ← rollback rewrites this

ingress:
  enabled: true
  className: alb               # AWS Load Balancer Controller
  annotations:
    alb.ingress.kubernetes.io/scheme: internal
    alb.ingress.kubernetes.io/target-type: ip
    alb.ingress.kubernetes.io/listen-ports: '[{"HTTPS":443},{"HTTP":80}]'
    alb.ingress.kubernetes.io/ssl-redirect: "443"
    alb.ingress.kubernetes.io/ssl-policy: ELBSecurityPolicy-TLS13-1-2-2021-06
    alb.ingress.kubernetes.io/group.name: payments-api-dev
    alb.ingress.kubernetes.io/healthcheck-path: /actuator/health
    alb.ingress.kubernetes.io/certificate-arn: arn:aws:acm:af-south-1:...:certificate/...
  hosts:
    - host: payments.dev.enterprise.io
      paths:
        - path: /api/v1/payments
          pathType: Prefix
  tls:
    - hosts: [payments.dev.enterprise.io]
      secretName: payments-dev-enterprise-io-tls
  certificateArn: arn:aws:acm:af-south-1:...:certificate/...
```

Comments, ordering of unrelated keys and unknown fields are preserved (SnakeYAML round-trip).

---

## 6. AWS setup

### 6.1 IRSA for the backend

`deploy/helm/eks-devops-portal/templates/serviceaccount.yaml` annotates the service account with
`eks.amazonaws.com/role-arn`. Minimum IAM policy:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": ["acm:RequestCertificate", "acm:DescribeCertificate", "acm:ListCertificates", "acm:AddTagsToCertificate", "acm:ListTagsForCertificate"], "Resource": "*" },
    { "Effect": "Allow", "Action": ["route53:ChangeResourceRecordSets", "route53:ListHostedZones", "route53:ListResourceRecordSets"], "Resource": "*" },
    { "Effect": "Allow", "Action": ["eks:DescribeCluster", "eks:ListClusters", "eks:AccessKubernetesApi"], "Resource": "*" }
  ]
}
```

Kubernetes RBAC is **read-only** on pods/deployments/ingresses (see `values.yaml → rbac.rules`). The portal has no
write verbs: it changes Git, not the cluster.

### 6.2 DNS validation

When a certificate is requested the portal returns the ACM `CNAME` record. Either:

- create it in Route 53 manually (the UI shows name + value), or
- let the portal create it (`createRoute53ValidationRecords`). The portal finds the most specific Route 53
  hosted zone for the record and upserts the CNAME (`Route53DnsService`), so issuance completes without manual DNS work.

ACM then issues the certificate; switching the domain to an ALB only requires the ARN to be in the ingress
annotations — which the portal already wrote.

### 6.3 ALB controller annotations

The editor maps UI fields to annotations:

| UI field | Annotation |
|---|---|
| Scheme | `alb.ingress.kubernetes.io/scheme` |
| Target type | `alb.ingress.kubernetes.io/target-type` |
| Certificate | `alb.ingress.kubernetes.io/certificate-arn` |
| TLS policy | `alb.ingress.kubernetes.io/ssl-policy` |
| Ingress group | `alb.ingress.kubernetes.io/group.name` |
| Actuator health path | `alb.ingress.kubernetes.io/healthcheck-path` |
| Probe interval / timeout | `alb.ingress.kubernetes.io/healthcheck-interval-seconds` / `healthcheck-timeout-seconds` |
| Healthy / unhealthy thresholds | `alb.ingress.kubernetes.io/healthy-threshold-count` / `unhealthy-threshold-count` |
| Success codes | `alb.ingress.kubernetes.io/success-codes` |
| WAF | `alb.ingress.kubernetes.io/wafv2-acl-arn` |

### 6.4 Actuator health checks per ingress

Every ingress the portal writes carries the Spring Boot Actuator health check, and the portal can run that same
probe on demand:

- Path defaults to the service's registered `healthCheckPath` (`/actuator/health`), with presets for
  `/actuator/health/liveness` and `/actuator/health/readiness` — the endpoints exposed by
  `management.endpoint.health.probes.enabled=true`.
- The probe is executed **in-cluster** against
  `http://{service}.{namespace}.svc.cluster.local:{port}{healthPath}` with a 3 s connect / 4 s request
  timeout, so a failure means the workload is unhealthy rather than the ALB or certificate.
- The result (HTTP status, `UP`/`DOWN`, latency, response body) is returned by
  `GET /api/services/{service}/health` and shown in the UI; healthy targets are summarised on the
  Ingress & TLS page.
- The same path and thresholds are written to the values file, so the ALB target group and the portal agree:

```yaml
alb.ingress.kubernetes.io/healthcheck-path: /actuator/health
alb.ingress.kubernetes.io/healthcheck-interval-seconds: "15"
alb.ingress.kubernetes.io/healthcheck-timeout-seconds: "5"
alb.ingress.kubernetes.io/healthy-threshold-count: "2"
alb.ingress.kubernetes.io/unhealthy-threshold-count: "3"
alb.ingress.kubernetes.io/success-codes: 200-399
alb.ingress.kubernetes.io/healthcheck-protocol: HTTP
```

---

## 7. GitHub & ArgoCD

**Token scopes** (`GITHUB_TOKEN` / GitHub App):

- `repo` (contents read/write) — read and commit values files
- `actions:read` — workflow runs for the delivery board

**ArgoCD:** each service resolves to an application named `{service}-{env}` (configurable via `argoAppPrefix`).
Rollback/ingress saves call `POST /api/v1/applications/{name}/sync` when “trigger sync” is enabled.

**Images:** GitHub Actions builds and pushes to **JFrog Artifactory**. The portal never authenticates to the
registry — the admin password rotates daily and automation should not depend on it. Instead it reads the
deployment's ReplicaSet revisions from EKS (§7.1).

### 7.1 How image history is built (no registry access)

| Question | Where the answer comes from |
|---|---|
| What is running now? | `Deployment` spec + running `Pod` image and `status.imageID` digest in the environment namespace |
| Which images ran before? | `ReplicaSet` revisions still owned by that `Deployment` — each keeps its container image, `deployment.kubernetes.io/revision` and creation time |
| Which build is a tag? | commit SHA parsed from the tag (`2.14.3-a1b2c3d`, `sha-a1b2c3d`) |
| Who deployed it? | `kubernetes.io/change-cause` when present, otherwise `ArgoCD` |

- No JFrog user, token or admin password is stored, requested or used. The `imageRepository` on a registered
  repository (`jfrog.example.com/docker-local/payments-api`) is recorded for reference and written to
  `image.repository` in the values file — it is never contacted.
- History is capped at five entries, newest revision first, de-duplicated by image, and matched to the running
  pod so the "currentlyRunning" slot is always truthful.
- Rollback only accepts a tag that appears in that environment's history, so a typo cannot push a bad tag to
  GitOps. A digest is only known while a revision's pods still exist (`status.imageID`); older entries simply
  carry no digest instead of a guessed one.
- `spec.revisionHistoryLimit` on the Deployment (Helm default 10) bounds how much history exists — five is all
  the portal ever shows.
- If you later want the full JFrog catalogue (tags built but never deployed), use a **JFrog robot account** with
  read-only package permissions and a token — never the admin account. That adapter is not part of the portal yet.

---

## 8. Logging & observability

Logs are plain SLF4J/Logback to stdout (CloudWatch-friendly), with a request id and the acting developer in the
MDC so a UI action can be traced end to end.

Every service declares its logger with Lombok, not boilerplate — `@Slf4j` generates the `private static final
Logger log` field at compile time:

```java
@Slf4j
@Service
public class HelmValuesGitOpsService {
    public String setImageTag(RegisteredRepository repo, EnvironmentName environment, String tag, String reason) {
        log.info("Rollback values committed service={} env={} tag={} path={} commit={}", ...);
    }
}
```

Lombok is `provided`/`optional` in `pom.xml` (declared as an `annotationProcessorPath` for `maven-compiler-plugin`
and excluded from the Spring Boot fat jar), so nothing ships to production. The two loggers that must keep a
hand-written name stay explicit: `AUDIT` (audit trail) and `com.devops.eksportal.request` (request filter).

| Logger | Purpose |
|---|---|
| `com.devops.eksportal.request` | One line per API call: method, path, status, duration |
| `AUDIT` | Every mutation: repo registered/removed, image rollback (with from/to tags + commit), ingress upsert/delete, ACM request |
| `com.devops.eksportal.service.*` | GitHub reads/commits, ArgoCD sync + status, live EKS workload lookups, ReplicaSet history, ALB ingress snapshots, Route 53 records, ACM requests, actuator probes |
| `com.devops.eksportal.controller.*` | Repository registration details, rejected requests, unhandled errors (with stack trace) |

Service log levels follow a rule: **mutations and results at `INFO`**, **reads and lookups at `DEBUG`**, **degraded
paths at `WARN`** (cluster unreachable, RBAC gap, ArgoCD or GitHub unavailable — the portal keeps serving), and
**unexpected failures at `ERROR`**. A missing deployment therefore reads as
`Live workload lookup failed cluster=… namespace=… service=…` followed by the explicit *no image running* state.

```text
2026-12-03T15:41:02.184+02:00 INFO  [req=8f2c41de] [actor=thabiso.m] [http-nio-8080-exec-3] c.d.e.request.RequestLoggingFilter - POST /api/services/rollback -> 200 (143 ms)
2026-12-03T15:41:02.180+02:00 WARN  [req=8f2c41de] [actor=thabiso.m] [http-nio-8080-exec-3] AUDIT - image-rollback actor=thabiso.m service=payments-api env=prod from=2.14.3 to=2.13.9 commit=9f3c2ac1 reason=5xx spike
```

- Request id: send `X-Request-Id` to correlate with the load balancer/ingress logs (the portal echoes it back).
- Actor: send `X-Actor` (or `X-Developer`) with the user's email; defaults to `developer`.
- Levels: `LOG_LEVEL_APP` (default `INFO`), `AUDIT` at `INFO`; tune at runtime via
  `POST /actuator/loggers/{name}` — `loggers` is exposed.
- Health: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` with details enabled;
  the Helm chart probes liveness/readiness on those paths.

---

## 9. Deploy the portal itself

```bash
helm upgrade --install deploy-control deploy/helm/eks-devops-portal \
  --namespace platform-tools --create-namespace \
  --set global.environment=dev \
  --set backend.image.tag=1.0.0 \
  --set frontend.image.tag=1.0.0 \
  --set ingress.hosts[0].host=deploy-control.dev.enterprise.io \
  --set ingress.annotations."alb\.ingress\.kubernetes\.io/certificate-arn"=arn:aws:acm:...
```

The API docs are served by the backend and proxied by nginx (`/swagger-ui`, `/v3/api-docs`). Dockerfiles exist
**only** for deployment: `deploy/helm` + CI build the images, local development runs
`mvn spring-boot:run` and `npm start` against a native PostgreSQL.

ArgoCD application manifest: [`deploy/argocd/application.yaml`](deploy/argocd/application.yaml).
CI: [`.github/workflows/portal-ci.yml`](.github/workflows/portal-ci.yml) builds/tests both apps, pushes multi-arch
images to the registry (`vars.CONTAINER_REGISTRY`, GHCR by default), bumps images and triggers the ArgoCD sync.
Set the repository/organisation variables `CONTAINER_REGISTRY`, `CONTAINER_PROJECT` and the secrets
`REGISTRY_USERNAME` / `REGISTRY_PASSWORD` (a JFrog robot account, not the admin password) to push to Artifactory.

---

## 10. Repository layout

```
backend/                     Spring Boot 3 / Java 21 API
  src/main/java/com/devops/eksportal/
    config/                  AWS + Kubernetes clients (kubeconfig / in-cluster), REST clients, CORS,
                             request logging filter, OpenAPI
    controller/              REST endpoints (services, ingress, certificates, repos, pipelines)
    service/                 ACM, EKS/K8s, image history from revisions, GitHub, ArgoCD, Helm values
                             GitOps, rollback, actuator health probes, audit log
    model/ repository/ dto/  JPA entities, repositories, DTO records
  src/main/resources/application.yml
  src/main/resources/db/migration/      Flyway schema (PostgreSQL)
frontend/                    Angular 21 SPA (signals, standalone, zoneless)
  src/app/core/              typed API client, environment store, toasts
  src/app/shared/            icon set, status pills, image timeline, rollback dialog
  src/app/pages/             overview, services, service detail, networking, repositories, delivery, environments
  src/styles.scss            design tokens (red & white)
mock-api/server.js           zero-dependency preview harness for the UI (not used by the backend)
deploy/helm/...              chart for the portal (IRSA, RBAC, ALB ingress, HPA, PDB)
deploy/argocd/               ArgoCD Application
.github/workflows/portal-ci.yml
```

---

## 11. Design notes

- **Red & white brand:** `--red-600 #d0021b` for primary actions and environment emphasis, white surfaces, ink
  greys for data density. Mock environments (dev, dev-1, dev-2, dev-3) use red dots/pills, promotion
  environments solid dark pills.
- **Density matters for DevOps:** tabular numerals, monospaced tags/ARNs/paths, 12–13 px body text, compact rows.
- **Explicit empty states:** a missing image is never hidden — it renders as a dashed empty timeline slot plus a
  “no image deployed” callout.
- **Safety rails:** production shows a guardrail chip, rollback is a commit (never a live override), and the
  Kubernetes integration is read-only.

### Useful next additions

- Promotion PRs (`dev → uat → prod`) generated from a diff of values files
- Image vulnerability summary from JFrog Xray scan results
- Cost + namespace quota per environment
- Audit trail view backed by the Git commit history of the values files
- Slack/Teams notification on rollback or certificate expiry

---

## 12. Notes for local preview

`frontend/angular.json` sets `allowedHosts: true` for the dev server so the hosted preview domain can load the app,
and `proxy.conf.json` forwards `/api` to the preview harness on port 8090. Both are development-only settings — remove
`allowedHosts` before exposing `ng serve` anywhere shared.
