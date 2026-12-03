# EKS Deployment Management Portal

A DevOps control plane for **AWS EKS** that lets developers manage **ALB ingress**, **ACM certificates**,
**container image history (last 5 builds)** and **one-click rollbacks** — without touching `kubectl`.
Every change is written into the **per-environment Helm values file** that **ArgoCD** deploys, so Git stays the
single source of truth.

- **Backend:** Spring Boot 3.4 · Java 21 · AWS SDK v2 (ACM, EKS, Route 53, STS) · Fabric8 Kubernetes client · PostgreSQL/H2
- **Frontend:** Angular 21 (standalone components, signals, zoneless) · red & white engineering console theme
- **Delivery:** GitHub Actions → GHCR → Helm values commit → ArgoCD → EKS
- **Ingress:** AWS Load Balancer Controller (ALB) annotations, TLS from AWS Certificate Manager

---

## 1. What the portal does

| Capability | Where | What happens |
|---|---|---|
| **Show the latest running image** | Overview, Services, Service detail | Reads the live EKS deployment/pods through the Kubernetes API — not just the Helm intent, so drift is visible |
| **Five-image history** | Service detail → Images & rollback | GHCR package versions (max 5) with tag, digest, commit SHA, author, workflow run |
| **Empty state** | Anywhere an image is missing | “No image running — GitHub Actions has not published a build to this environment yet.” |
| **Rollback** | Service card / image table | Rewrites `image.tag` in `values-{env}.yaml`, commits to GitHub, optionally triggers ArgoCD sync |
| **ALB ingress editor** | Service detail → ALB ingress | Generates `alb.ingress.kubernetes.io/*` annotations, host/path rules and TLS block into Helm values |
| **ACM certificates** | Ingress & TLS, Service detail | Requests DNS-validated certificates, shows the CNAME validation records, injects the ARN into the ingress values |
| **Register repositories** | Repositories | Microservices, Angular frontends **and monoliths** — configurable GitHub URL + `values-{env}.yaml` path pattern |
| **Environments** | Top bar / Environments | `dev`, `dev-1`, `dev-2`, `dev-3` (mock) · `sit`, `uat`, `hotfix`, `prod` (promotion) |
| **Delivery board** | Delivery | GitHub Actions workflow runs + ArgoCD sync/health per application |

### Environment matrix

| Environment | Kind | EKS cluster | Namespace | Values file |
|---|---|---|---|---|
| dev | mock | `eks-dev-sandbox` | `dev-ns` | `values-dev.yaml` |
| dev-1 | mock | `eks-dev-sandbox` | `dev-1-ns` | `values-dev-1.yaml` |
| dev-2 | mock | `eks-dev-sandbox` | `dev-2-ns` | `values-dev-2.yaml` |
| dev-3 | mock | `eks-dev-sandbox` | `dev-3-ns` | `values-dev-3.yaml` |
| sit | promotion | `eks-nonprod-cluster` | `sit-ns` | `values-sit.yaml` |
| uat | promotion | `eks-nonprod-cluster` | `uat-ns` | `values-uat.yaml` |
| hotfix | promotion | `eks-preprod-cluster` | `hotfix-ns` | `values-hotfix.yaml` |
| prod | promotion | `eks-prod-cluster` | `prod-ns` | `values-prod.yaml` |

The catalogue is code — add an entry in `backend/.../model/EnvironmentName.java` and it appears in the API and the UI.

---

## 2. Architecture

```
 ┌──────────────────────────────┐        ┌──────────────────────────────────────────┐
 │  Angular 21 portal (SPA)     │  /api  │  Spring Boot 3 / Java 21                 │
 │  • environment switcher      ├───────►│  • ServiceImageController (GHCR + EKS)   │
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
                                          GitHub Actions ──► GHCR ───┘
```

**Golden rule:** the portal never applies manifests. It commits to the environment values file; ArgoCD is the only
deployer. That keeps every ingress, certificate and rollback auditable in Git history.

---

## 3. Quick start (no AWS needed)

The repo ships with a sandbox (`DEVOPS_MOCK_MODE=true`, default) that serves deterministic data for all eight
environments: images, ingresses, certificates, pipelines. Registration/rollback mutations are held in memory.

### Option A — frontend + lightweight mock API (fastest, zero Java install)

```bash
# terminal 1 — mock backend that mirrors the Spring API contract
node mock-api/server.js            # http://localhost:8090

# terminal 2 — Angular dev server (proxies /api → 8090)
cd frontend
npm install
npm start                          # http://localhost:4200
```

### Option B — full stack

```bash
# backend (JDK 21 + Maven)
cd backend
mvn spring-boot:run                # http://localhost:8080

# frontend (proxy points at 8090, switch it to 8080 if you run the real backend)
cd frontend
npm start
```

> To point the dev proxy at the Spring backend, change `target` in `frontend/proxy.conf.json` to
> `http://127.0.0.1:8080`. The mock server exists only so the UI can be explored without Java/AWS.

### Going live

```bash
export DEVOPS_MOCK_MODE=false
export AWS_REGION=af-south-1
export GITHUB_TOKEN=ghp_xxx              # read:packages, repo (contents:write for values commits)
export GITHUB_ORG=enterprise-org
export ARGOCD_SERVER_URL=https://argocd.internal.enterprise.io
export ARGOCD_AUTH_TOKEN=...
export SPRING_DATASOURCE_URL=jdbc:postgresql://...
```

---

## 4. API reference

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/portal/config` | Mock/live mode, region, cluster |
| GET | `/api/environments` | Environment catalogue |
| GET | `/api/services?environment=dev` | Service dashboards (running image, 5-image history, Argo state) |
| GET | `/api/services/{service}?environment=dev` | Single service dashboard |
| GET | `/api/services/{service}/images?environment=dev` | Last 5 GHCR images |
| POST | `/api/services/rollback` | `{serviceName, environment, targetImageTag, reason, triggerArgoSync}` |
| GET | `/api/repositories` | Registered repos (microservice/frontend/monolith) |
| POST | `/api/repositories` | Register repo + Helm values path pattern |
| DELETE | `/api/repositories/{id}` | Remove repo |
| GET | `/api/repositories/{service}/helm-values?environment=dev` | Resolved path + raw YAML |
| GET | `/api/ingress?environment=dev` | ALB ingresses (K8s API in live mode) |
| PUT | `/api/ingress/{service}` | Write ALB annotations/hosts/TLS into values |
| DELETE | `/api/ingress/{service}?environment=dev` | Remove ingress |
| GET | `/api/certificates?environment=dev` | ACM certificates + DNS validation records |
| POST | `/api/certificates` | Request DNS-validated certificate |
| GET | `/api/pipelines?environment=dev` | GitHub Actions runs + ArgoCD status |
| GET | `/api/eks/clusters` | EKS control planes (AWS EKS API): version, status, endpoint |

Errors use RFC 7807 `ProblemDetail` (`title`, `detail`, `status`).

---

## 5. The Helm values contract

Any repository — microservice, frontend or monolith — is registered with a path pattern containing `{env}`:

```
helm/values-{env}.yaml                    → helm/values-dev-2.yaml
deploy/helm/values-{env}.yaml             → deploy/helm/values-uat.yaml
charts/orders-api/values-{env}.yaml       → charts/orders-api/values-prod.yaml
deploy/legacy/values-{env}.yaml           → monolith, same contract
```

The portal reads and rewrites only these keys:

```yaml
image:
  repository: ghcr.io/enterprise-org/payments-api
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
| Health check path | `alb.ingress.kubernetes.io/healthcheck-path` |
| WAF | `alb.ingress.kubernetes.io/wafv2-acl-arn` |

---

## 7. GitHub & ArgoCD

**Token scopes** (`GITHUB_TOKEN` / GitHub App):

- `repo` (contents read/write) — read and commit values files
- `read:packages` — list GHCR image versions
- `actions:read` — workflow runs for the delivery board

**ArgoCD:** each service resolves to an application named `{service}-{env}` (configurable via `argoAppPrefix`).
Rollback/ingress saves call `POST /api/v1/applications/{name}/sync` when “trigger sync” is enabled.

**Images:** GitHub Actions builds and pushes to GHCR; the delivery board links straight to the workflow run, and the
portal matches the running image digest from EKS with the GHCR tag.

---

## 8. Deploy the portal itself

```bash
helm upgrade --install deploy-control deploy/helm/eks-devops-portal \
  --namespace platform-tools --create-namespace \
  --set global.environment=dev \
  --set backend.image.tag=1.0.0 \
  --set frontend.image.tag=1.0.0 \
  --set ingress.hosts[0].host=deploy-control.dev.enterprise.io \
  --set ingress.annotations."alb\.ingress\.kubernetes\.io/certificate-arn"=arn:aws:acm:...
```

ArgoCD application manifest: [`deploy/argocd/application.yaml`](deploy/argocd/application.yaml).
CI: [`.github/workflows/portal-ci.yml`](.github/workflows/portal-ci.yml) builds/tests both apps, pushes multi-arch
images to GHCR, bumps images and triggers the ArgoCD sync.

---

## 9. Repository layout

```
backend/                     Spring Boot 3 / Java 21 API
  src/main/java/com/devops/eksportal/
    config/                  AWS + Kubernetes + REST clients, CORS
    controller/              REST endpoints (services, ingress, certificates, repos, pipelines)
    service/                 ACM, EKS/K8s, GHCR, GitHub, ArgoCD, Helm values GitOps, rollback, demo data
    model/ repository/ dto/  JPA entities, repositories, DTO records
  src/main/resources/application.yml
frontend/                    Angular 21 SPA (signals, standalone, zoneless)
  src/app/core/              typed API client, environment store, toasts
  src/app/shared/            icon set, status pills, image timeline, rollback dialog
  src/app/pages/             overview, services, service detail, networking, repositories, delivery, environments
  src/styles.scss            design tokens (red & white)
mock-api/server.js           zero-dependency mock of the REST contract (sandbox demo)
deploy/helm/...              chart for the portal (IRSA, RBAC, ALB ingress, HPA, PDB)
deploy/argocd/               ArgoCD Application
.github/workflows/portal-ci.yml
```

---

## 10. Design notes

- **Red & white brand:** `--red-600 #d0021b` for primary actions and environment emphasis, white surfaces, ink
  greys for data density. Mock environments use red dots/pills, promotion environments solid dark pills.
- **Density matters for DevOps:** tabular numerals, monospaced tags/ARNs/paths, 12–13 px body text, compact rows.
- **Explicit empty states:** a missing image is never hidden — it renders as a dashed empty timeline slot plus a
  “no image deployed” callout.
- **Safety rails:** production shows a guardrail chip, rollback is a commit (never a live override), and the
  Kubernetes integration is read-only.

### Useful next additions

- Promotion PRs (`dev → uat → prod`) generated from a diff of values files
- Image vulnerability summary from ECR/GHCR scan results
- Cost + namespace quota per environment
- Audit trail view backed by the Git commit history of the values files
- Slack/Teams notification on rollback or certificate expiry

---

## 11. Notes for local preview

`frontend/angular.json` sets `allowedHosts: true` for the dev server so the hosted preview domain can load the app,
and `proxy.conf.json` forwards `/api` to the mock server on port 8090. Both are development-only settings — remove
`allowedHosts` before exposing `ng serve` anywhere shared.
