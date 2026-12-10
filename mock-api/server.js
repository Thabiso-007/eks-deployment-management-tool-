#!/usr/bin/env node
/**
 * Zero-dependency mock of the Spring Boot backend API.
 *
 * It mirrors the exact JSON contract of the real backend so the Angular portal can be
 * explored without AWS, EKS, JFrog or GitHub credentials:
 *
 *   node mock-api/server.js        → http://localhost:8090
 *   npm start (in /frontend)       → proxies /api to port 8090
 *
 * The real implementation lives in /backend (Spring Boot 3 / Java 21).
 */
const http = require('node:http');

const PORT = Number(process.env.MOCK_API_PORT || 8090);
const MOCK_ENVS = ['dev', 'dev-1', 'dev-2', 'dev-3'];
const PROMOTION_ENVS = ['sit', 'uat', 'hotfix', 'prod'];
const ALL_ENVS = [...MOCK_ENVS, ...PROMOTION_ENVS];

const CLUSTERS = {
  dev: ['eks-dev-sandbox', 'dev-ns'],
  'dev-1': ['eks-dev-sandbox', 'dev-1-ns'],
  'dev-2': ['eks-dev-sandbox', 'dev-2-ns'],
  'dev-3': ['eks-dev-sandbox', 'dev-3-ns'],
  sit: ['eks-nonprod-cluster', 'sit-ns'],
  uat: ['eks-nonprod-cluster', 'uat-ns'],
  hotfix: ['eks-preprod-cluster', 'hotfix-ns'],
  prod: ['eks-prod-cluster', 'prod-ns'],
};

const AWS_ACCOUNTS = {
  nonprod: { id: '222222222222', label: 'nonprod', region: 'af-south-1' },
  prod: { id: '333333333333', label: 'prod', region: 'af-south-1' },
};
const accountFor = (env) => (env === 'prod' ? AWS_ACCOUNTS.prod : AWS_ACCOUNTS.nonprod);

const TAG_CATALOG = {
  'payments-api': ['2.14.3', '2.14.2', '2.13.9', '2.13.5', '2.12.0'],
  'customer-portal': ['5.2.0', '5.1.4', '5.1.2', '5.0.9', '5.0.1'],
  'orders-api': ['1.9.0', '1.8.7', '1.8.3', '1.7.9', '1.7.1'],
  'notification-worker': ['3.4.1', '3.4.0', '3.3.6', '3.3.2', '3.2.8'],
  'invoice-monolith': ['7.21.4', '7.21.1', '7.20.8', '7.20.2', '7.19.6'],
  'reporting-batch': ['0.9.2', '0.9.1', '0.9.0', '0.8.7', '0.8.5'],
  'loyalty-api': ['1.2.5', '1.2.4', '1.2.2', '1.1.9', '1.1.5'],
};

let seq = 100;
const uid = () => `repo-${++seq}`;
const now = () => new Date().toISOString();
const hoursAgo = (h) => new Date(Date.now() - h * 3_600_000).toISOString();
const daysFromNow = (d) => new Date(Date.now() + d * 86_400_000).toISOString();

const repositories = [
  repo('payments-api', 'MICROSERVICE', '.sub/nucleus/{service}/charts/values-{env}.yaml', 'payments-squad', 8080),
  repo('customer-portal', 'FRONTEND', 'deploy/helm/values-{env}.yaml', 'web-experience', 80),
  repo('orders-api', 'MICROSERVICE', '.sub/nucleus/{service}/charts/values-{env}.yaml', 'order-squad', 8080),
  repo('notification-worker', 'MICROSERVICE', '.sub/nucleus/{service}/charts/values-{env}.yaml', 'platform-messaging', 8080),
  repo('invoice-monolith', 'MONOLITH', 'deploy/legacy/values-{env}.yaml', 'billing-core', 9090),
  repo('reporting-batch', 'MONOLITH', 'deploy/legacy/values-{env}.yaml', 'data-platform', 8081),
  repo('loyalty-api', 'MICROSERVICE', '.sub/nucleus/{service}/charts/values-{env}.yaml', 'rewards-squad', 8080),
];

function cluster(name, version, endpoint, platformVersion, accountName) {
  const account = AWS_ACCOUNTS[accountName];
  return {
    name,
    version,
    status: 'ACTIVE',
    endpoint,
    arn: `arn:aws:eks:${account.region}:${account.id}:cluster/${name}`,
    platformVersion,
    awsAccountId: account.id,
    awsAccountLabel: account.label,
  };
}

function repo(serviceName, architectureType, pattern, team, port) {
  return {
    id: uid(),
    serviceName,
    architectureType,
    githubRepoUrl: `https://github.com/enterprise-org/${serviceName}`,
    defaultBranch: 'main',
    helmValuesPathPattern: pattern,
    imageRepository: `jfrog.example.com/docker-local/${serviceName}`,
    argoAppPrefix: serviceName,
    teamOwner: team,
    servicePort: port,
    healthCheckPath: architectureType === 'MONOLITH' ? '/health' : '/actuator/health',
    registeredAt: hoursAgo(24 * 120),
  };
}

const images = new Map();
const ingresses = new Map();
const certificates = new Map();

const envIndex = (env) => {
  if (env === 'dev' || env === 'dev-1') return 0;
  if (env === 'dev-2' || env === 'dev-3') return 1;
  if (env === 'sit' || env === 'uat') return 2;
  return 3;
};

const noImage = (service, env) =>
  (service === 'notification-worker' && (env === 'dev-2' || env === 'dev-3')) ||
  (service === 'reporting-batch' && env === 'hotfix');

function key(service, env) {
  return `${service}|${env}`;
}

function imagesFor(service, env) {
  const k = key(service, env);
  if (!images.has(k)) {
    images.set(k, generateImages(service, env));
  }
  return images.get(k);
}

function generateImages(service, env) {
  if (noImage(service, env)) return [];
  const tags = TAG_CATALOG[service] || ['1.0.0', '0.9.0', '0.8.0', '0.7.0', '0.6.0'];
  const offset = Math.min(envIndex(env), 2);
  const seed = [...`${service}${env}`].reduce((a, c) => a + c.charCodeAt(0), 0);
  const shaPrefix = seed.toString(16).padStart(6, '0');
  const result = [];
  for (let i = 0; i < Math.min(5, tags.length - offset); i += 1) {
    const tag = tags[offset + i];
    result.push({
      tag,
      digest: `sha256:${(seed * (i + 7)).toString(16).padEnd(12, 'a').slice(0, 12)}a1b2c3d4e5f6`,
      fullImageRef: `jfrog.example.com/docker-local/${service}:${tag}`,
      pushedAt: hoursAgo(i * 3 + envIndex(env) + 1),
      gitCommitSha: `${shaPrefix}${'0'.repeat(34)}`,
      // Mirrors the backend: provenance comes from the ReplicaSet change-cause, not a registry.
      author: 'ArgoCD',
      workflowRunUrl: null,
      currentlyRunning: i === 0,
    });
  }
  return result;
}

function latestRunning(service, env) {
  const list = imagesFor(service, env);
  return list.find((i) => i.currentlyRunning) || list[0] || null;
}

function dashboard(r, env) {
  const list = imagesFor(r.serviceName, env);
  const running = latestRunning(r.serviceName, env);
  const idx = envIndex(env);
  return {
    serviceName: r.serviceName,
    architectureType: r.architectureType,
    environment: env,
    mockEnvironment: MOCK_ENVS.includes(env),
    hasRunningImage: Boolean(running),
    statusMessage: running
      ? `Running ${running.tag} · deployed via ArgoCD`
      : 'No image running — GitHub Actions has not published a build to this environment yet.',
    latestRunningImage: running,
    recentImages: list.slice(0, 5),
    desiredReplicas: idx === 2 ? 4 : 2,
    readyReplicas: running ? (idx === 3 ? 2 : 2) : 0,
    argoSyncStatus: idx === 1 && r.serviceName === 'loyalty-api' ? 'OutOfSync' : 'Synced',
    argoHealthStatus: running ? 'Healthy' : 'Degraded',
  };
}

/* ---------- certificates ---------- */
function cert(arn, domain, sans, status, env, alb, days) {
  const records =
    status === 'ISSUED'
      ? []
      : [
          {
            domainName: domain,
            recordName: `_${Math.abs(hash(domain)).toString(16).slice(0, 20)}.${domain}.`,
            recordType: 'CNAME',
            recordValue: `_${Math.abs(hash(domain + 'acm')).toString(16)}.acm-validations.aws.`,
            validationStatus: status === 'PENDING_VALIDATION' ? 'SUCCESS' : 'FAILED',
          },
        ];
  return {
    certificateArn: arn,
    domainName: domain,
    subjectAlternativeNames: sans,
    status,
    environment: env,
    inUseByAlb: alb,
    issuedAt: hoursAgo(24 * 200),
    notAfter: daysFromNow(days),
    awsAccountId: accountFor(env).id,
    dnsValidationRecords: records,
  };
}

function hash(str) {
  let h = 0;
  for (let i = 0; i < str.length; i += 1) {
    h = (h * 31 + str.charCodeAt(i)) | 0;
  }
  return h;
}

const ACM = 'arn:aws:acm:af-south-1:114997845236:certificate';
certificates.set('dev', [cert(`${ACM}/8f2c41de-dev`, '*.dev.enterprise.io', ['*.dev.enterprise.io', 'dev.enterprise.io'], 'ISSUED', 'dev', 'k8s-devshared-1a2b3c4d5e.elb.af-south-1.amazonaws.com', 210)]);
certificates.set('dev-1', [cert(`${ACM}/91ab77fd-dev1`, '*.dev-1.enterprise.io', ['*.dev-1.enterprise.io'], 'PENDING_VALIDATION', 'dev-1', null, 300)]);
certificates.set('dev-2', [cert(`${ACM}/74cd90ab-dev2`, '*.dev-2.enterprise.io', ['*.dev-2.enterprise.io', 'api.dev-2.enterprise.io'], 'ISSUED', 'dev-2', 'k8s-dev2-shared-9f8e7d6c.elb.af-south-1.amazonaws.com', 180)]);
certificates.set('dev-3', []);
certificates.set('sit', [cert(`${ACM}/31ee08bc-sit`, '*.sit.enterprise.io', ['*.sit.enterprise.io', 'sit.enterprise.io'], 'ISSUED', 'sit', 'k8s-sit-shared-1a2b.elb.af-south-1.amazonaws.com', 240)]);
certificates.set('uat', [cert(`${ACM}/55bc21aa-uat`, '*.uat.enterprise.io', ['*.uat.enterprise.io', 'uat.enterprise.io'], 'ISSUED', 'uat', 'k8s-uat-shared-77ac.elb.af-south-1.amazonaws.com', 200)]);
certificates.set('hotfix', [cert(`${ACM}/ab7781cd-hotfix`, '*.hotfix.enterprise.io', ['*.hotfix.enterprise.io'], 'EXPIRED', 'hotfix', 'k8s-hotfix-shared-55aa.elb.af-south-1.amazonaws.com', -12)]);
certificates.set('prod', [
  cert(`${ACM}/1f0a9d33-prod`, '*.enterprise.io', ['*.enterprise.io', 'enterprise.io'], 'ISSUED', 'prod', 'k8s-prodshop-0a1b2c3d.elb.af-south-1.amazonaws.com', 120),
  cert(`${ACM}/2b9cab01-prod-api`, 'api.enterprise.io', ['api.enterprise.io', 'partner.enterprise.io'], 'ISSUED', 'prod', 'k8s-prodapi-4e5f6a7b.elb.af-south-1.amazonaws.com', 95),
]);

function annotationsFor(env, host, group, certArn, scheme) {
  return {
    'alb.ingress.kubernetes.io/scheme': scheme,
    'alb.ingress.kubernetes.io/target-type': 'ip',
    'alb.ingress.kubernetes.io/listen-ports': '[{"HTTPS":443},{"HTTP":80}]',
    'alb.ingress.kubernetes.io/ssl-redirect': '443',
    'alb.ingress.kubernetes.io/ssl-policy': 'ELBSecurityPolicy-TLS13-1-2-2021-06',
    'alb.ingress.kubernetes.io/group.name': group,
    'alb.ingress.kubernetes.io/healthcheck-path': '/actuator/health',
    'alb.ingress.kubernetes.io/healthcheck-interval-seconds': '15',
    'alb.ingress.kubernetes.io/healthcheck-timeout-seconds': '5',
    'alb.ingress.kubernetes.io/healthy-threshold-count': '2',
    'alb.ingress.kubernetes.io/unhealthy-threshold-count': '3',
    'alb.ingress.kubernetes.io/success-codes': '200-399',
    'alb.ingress.kubernetes.io/healthcheck-protocol': 'HTTP',
    ...(certArn ? { 'alb.ingress.kubernetes.io/certificate-arn': certArn } : {}),
  };
}

function helmYaml(service, env, host, path, certArn, annotations) {
  const tag = latestRunning(service, env)?.tag || '';
  const lines = [
    `# values-${env}.yaml — ${service} (${env.toUpperCase()})`,
    '# Managed through the EKS DevOps Portal. ArgoCD watches this file.',
    `replicaCount: ${MOCK_ENVS.includes(env) ? 2 : 4}`,
    '',
    'image:',
    `  repository: jfrog.example.com/docker-local/${service}`,
    `  tag: "${tag}"`,
    '  pullPolicy: IfNotPresent',
    '',
    'imagePullSecrets:',
    '  - name: jfrog-pull-secret',
    '',
    'service:',
    '  type: ClusterIP',
    '  port: 80',
    '',
    'resources:',
    '  requests:',
    '    cpu: 100m',
    '    memory: 256Mi',
    '  limits:',
    '    cpu: 500m',
    '    memory: 512Mi',
    '',
    'ingress:',
  ];
  if (!host) {
    lines.push('  enabled: false', '  className: alb', '  annotations: {}', '  hosts: []');
  } else {
    lines.push('  enabled: true', '  className: alb', '  annotations:');
    Object.entries(annotations).forEach(([k, v]) => lines.push(`    ${k}: "${v}"`));
    lines.push(
      '  hosts:',
      `    - host: ${host}`,
      '      paths:',
      `        - path: ${path || '/'}`,
      '          pathType: Prefix',
      '  tls:',
      '    - hosts:',
      `        - ${host}`,
      `      secretName: ${host.replaceAll('.', '-')}-tls`,
    );
    if (certArn) lines.push(`  certificateArn: ${certArn}`);
  }
  lines.push('', 'env:', `  SPRING_PROFILES_ACTIVE: ${env}`, `  LOG_LEVEL: ${MOCK_ENVS.includes(env) ? 'DEBUG' : 'INFO'}`, '', `environment: ${env}`, `namespace: ${CLUSTERS[env][1]}`, `cluster: ${CLUSTERS[env][0]}`);
  return lines.join('\n');
}

function ingressFor(service, env) {
  const k = key(service, env);
  if (!ingresses.has(k)) return null;
  return ingresses.get(k);
}

function buildIngress(service, env, host, path, group, certArn, scheme) {
  const annotations = annotationsFor(env, host, group, certArn, scheme);
  const repository = repositories.find((r) => r.serviceName === service);
  return {
    serviceName: service,
    environment: env,
    enabled: true,
    ingressClassName: 'alb',
    host,
    path: path || '/',
    albDnsName: `k8s-${host.replaceAll('.', '')}-${Math.abs(hash(host) % 1000000)}.elb.af-south-1.amazonaws.com`,
    scheme,
    targetType: 'ip',
    certificateArn: certArn || null,
    sslPolicy: 'ELBSecurityPolicy-TLS13-1-2-2021-06',
    groupName: group,
    healthcheckPath: '/actuator/health',
    annotations,
    helmValuesPath: (repository?.helmValuesPathPattern || 'helm/values-{env}.yaml').replace('{env}', env),
    helmYamlSnippet: helmYaml(service, env, host, path, certArn, annotations),
  };
}

ALL_ENVS.forEach((env) => {
  const domain = env === 'prod' ? 'enterprise.io' : `${env}.enterprise.io`;
  const scheme = ['prod', 'uat', 'sit'].includes(env) ? 'internet-facing' : 'internal';
  const certArn = (certificates.get(env) || []).find((c) => c.status === 'ISSUED')?.certificateArn || null;
  ingresses.set(key('payments-api', env), buildIngress('payments-api', env, `payments.${domain}`, '/api/v1/payments', `payments-api-${env}`, certArn, scheme));
  ingresses.set(key('customer-portal', env), buildIngress('customer-portal', env, `portal.${domain}`, '/', `customer-portal-${env}`, certArn, 'internet-facing'));
  if (env === 'dev' || env === 'uat') {
    ingresses.set(key('invoice-monolith', env), buildIngress('invoice-monolith', env, `invoices.${domain}`, '/invoices', `billing-${env}`, certArn, scheme));
  }
});


/* ---------- API reference (preview harness) ---------- */
const API_ROUTES = [
  ['GET', '/api/portal/config', 'Portal mode, region and default cluster', 'Portal'],
  ['GET', '/api/environments', 'Eight environments with cluster and namespace', 'Environments'],
  ['GET', '/api/services?environment=dev', 'Service dashboards: running image + last 5 builds', 'Services'],
  ['GET', '/api/services/{service}', 'Single service dashboard', 'Services'],
  ['GET', '/api/services/{service}/images', 'Last five images from EKS revisions', 'Services'],
  ['GET', '/api/services/{service}/health', 'Actuator health probe + ALB verdict', 'Services'],
  ['POST', '/api/services/rollback', 'Rewrite image.tag and trigger ArgoCD', 'Services'],
  ['GET', '/api/ingress?environment=dev', 'ALB ingresses for the environment', 'Ingress'],
  ['PUT', '/api/ingress/{service}', 'Write ALB annotations, hosts and TLS into values', 'Ingress'],
  ['DELETE', '/api/ingress/{service}?environment=dev', 'Remove an ingress', 'Ingress'],
  ['GET', '/api/certificates?environment=dev', 'ACM certificates + DNS validation records', 'Certificates'],
  ['POST', '/api/certificates', 'Request a DNS-validated ACM certificate', 'Certificates'],
  ['GET', '/api/repositories', 'Registered microservices, frontends and monoliths', 'Repositories'],
  ['POST', '/api/repositories', 'Register a repository + values path pattern', 'Repositories'],
  ['GET', '/api/repositories/{service}/helm-values?environment=dev', 'Resolved values path and YAML', 'Repositories'],
  ['GET', '/api/pipelines?environment=dev', 'GitHub Actions runs + ArgoCD state', 'Delivery'],
  ['GET', '/api/eks/clusters', 'EKS control planes (AWS EKS API)', 'Clusters'],
];

function apiReferenceHtml() {
  const groups = [...new Set(API_ROUTES.map((r) => r[3]))];
  const sections = groups
    .map(
      (group) => `
      <section>
        <h2>${group}</h2>
        <table>
          <thead><tr><th>Method</th><th>Path</th><th>Description</th></tr></thead>
          <tbody>
            ${API_ROUTES.filter((r) => r[3] === group)
              .map(
                ([method, route, summary]) => `
              <tr>
                <td><span class="method method--${method.toLowerCase()}">${method}</span></td>
                <td class="mono">${route}</td>
                <td>${summary}</td>
              </tr>`,
              )
              .join('')}
          </tbody>
        </table>
      </section>`,
    )
    .join('');

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>API reference · EKS Deploy Control</title>
  <style>
    :root { --red:#d0021b; --ink:#121317; --muted:#6b7280; --line:#e6e8ec; }
    * { box-sizing: border-box; }
    body { margin:0; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Arial,sans-serif; color:var(--ink); background:#f7f7f8; font-size:14px; }
    header { background:#fff; border-bottom:1px solid var(--line); border-top:3px solid var(--red); padding:18px 28px; }
    header h1 { margin:0 0 4px; font-size:20px; letter-spacing:-.02em; }
    header p { margin:0; color:var(--muted); font-size:13px; max-width:820px; }
    .badge { display:inline-block; margin-top:10px; background:#fff1f2; color:#a80015; border:1px solid #ffc2c7; border-radius:999px; padding:3px 10px; font-size:11px; font-weight:700; letter-spacing:.04em; text-transform:uppercase; }
    main { max-width:1100px; margin:0 auto; padding:22px 28px 60px; display:flex; flex-direction:column; gap:20px; }
    section { background:#fff; border:1px solid var(--line); border-radius:10px; overflow:hidden; }
    h2 { margin:0; padding:12px 16px; font-size:12px; letter-spacing:.08em; text-transform:uppercase; color:var(--muted); border-bottom:1px solid var(--line); background:#fcfcfd; }
    table { width:100%; border-collapse:collapse; }
    th { text-align:left; font-size:10.5px; letter-spacing:.07em; text-transform:uppercase; color:#a3a8b2; padding:9px 16px; border-bottom:1px solid var(--line); }
    td { padding:10px 16px; border-bottom:1px solid var(--line); font-size:12.5px; vertical-align:top; }
    tr:last-child td { border-bottom:none; }
    .mono { font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace; font-size:11.5px; color:#2c2f37; }
    .method { display:inline-block; min-width:54px; text-align:center; border-radius:4px; padding:2px 6px; font-size:10px; font-weight:800; letter-spacing:.05em; }
    .method--get { background:#eef2f7; color:#334155; }
    .method--post { background:#e9f7f1; color:#0f8a5f; }
    .method--put { background:#fdf3e2; color:#a56100; }
    .method--delete { background:#fff1f2; color:#a80015; }
    .note { background:#fff; border:1px solid var(--line); border-left:3px solid var(--red); border-radius:10px; padding:14px 16px; font-size:12.5px; color:#40444f; line-height:1.7; }
    .note strong { color:var(--ink); }
    a { color:#d0021b; }
    code { background:#f4f5f7; border:1px solid var(--line); border-radius:4px; padding:1px 5px; font-family:ui-monospace,Menlo,monospace; font-size:11.5px; }
  </style>
</head>
<body>
  <header>
    <h1>EKS Deployment Management Portal · API reference</h1>
    <p>ALB ingress, ACM certificates, EKS image history, rollback and actuator health checks — every mutation is a GitOps commit that ArgoCD deploys.</p>
    <span class="badge">preview harness · port 8090</span>
  </header>
  <main>
    <div class="note">
      <strong>You are viewing the UI preview harness.</strong> It mirrors the Spring API for browser previews only.
      In the Spring Boot backend, springdoc serves the
      generated OpenAPI 3 contract at <code>/v3/api-docs</code> and interactive Swagger UI at
      <code>/swagger-ui.html</code>. Swagger UI is disabled in the <code>prod</code> profile unless
      <code>SPRINGDOC_ENABLED=true</code> is set. Send <code>X-Actor</code> to identify the developer in the audit log.
    </div>
    ${sections}
  </main>
</body>
</html>`;
}

/* ---------- HTTP plumbing ---------- */
const json = (res, status, body) => {
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Methods': 'GET,POST,PUT,DELETE,OPTIONS',
    'Access-Control-Allow-Headers': '*',
    'Cache-Control': 'no-store',
  });
  res.end(body === undefined ? '' : JSON.stringify(body));
};

const readBody = (req) =>
  new Promise((resolve, reject) => {
    let data = '';
    req.on('data', (chunk) => {
      data += chunk;
      if (data.length > 1_000_000) req.destroy();
    });
    req.on('end', () => {
      try {
        resolve(data ? JSON.parse(data) : {});
      } catch (err) {
        reject(err);
      }
    });
    req.on('error', reject);
  });

function pipelines(env) {
  return repositories.map((r, i) => {
    const conclusion = i % 5 === 2 ? 'failure' : 'success';
    return {
      serviceName: r.serviceName,
      workflowName: 'build-and-deploy.yml',
      branch: 'main',
      commitSha: `${Math.abs(hash(r.serviceName + env)).toString(16)}9f3c`,
      status: conclusion === 'success' ? 'completed' : 'in_progress',
      conclusion,
      argoAppName: `${r.argoAppPrefix}-${env}`,
      argoSyncStatus: i % 4 === 1 ? 'OutOfSync' : 'Synced',
      argoHealthStatus: conclusion === 'success' ? 'Healthy' : 'Progressing',
      updatedAt: hoursAgo((i * 37 + 5) / 60),
      runUrl: `https://github.com/enterprise-org/${r.serviceName}/actions`,
    };
  });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host}`);
  const path = url.pathname;
  const env = url.searchParams.get('environment') || 'dev';
  const segments = path.split('/').filter(Boolean);

  if (req.method === 'OPTIONS') return json(res, 204);

  try {
    if (path === '/health') return json(res, 200, { status: 'UP' });

    if (path === '/swagger-ui' || path === '/swagger-ui/' || path === '/swagger-ui.html') {
      res.writeHead(302, { Location: '/swagger-ui/index.html' });
      return res.end();
    }

    if (path === '/swagger-ui/index.html' || path === '/swagger-ui/swagger-initializer.js') {
      res.writeHead(200, { 'Content-Type': path.endsWith('.js') ? 'application/javascript' : 'text/html; charset=utf-8' });
      return res.end(path.endsWith('.js') ? '' : apiReferenceHtml());
    }

    if (path === '/v3/api-docs') {
      return json(res, 200, {
        openapi: '3.0.1',
        info: {
          title: 'EKS Deployment Management Portal API (preview harness)',
          version: '1.0.0',
          description: 'Mock of the Spring Boot contract. The real service generates this document from annotations.',
        },
        paths: API_ROUTES.reduce((acc, [method, route, summary]) => {
          const key = route.split('?')[0];
          acc[key] = acc[key] || {};
          acc[key][method.toLowerCase()] = { summary };
          return acc;
        }, {}),
      });
    }

    if (path === '/api/portal/config') {
      return json(res, 200, {
        awsRegion: 'af-south-1',
        defaultCluster: 'eks-enterprise-cluster',
        application: 'EKS Deployment Management Portal',
        version: '1.0.0',
        clusterAccess: {
          mode: 'kubeconfig',
          kubeconfigPath: '~/.kube/config',
          pinnedContext: '',
          contexts: ['eks-dev-sandbox', 'eks-nonprod-cluster', 'eks-preprod-cluster', 'eks-prod-cluster'],
        },
      });
    }

    if (path === '/api/environments') {
      return json(
        res,
        200,
        ALL_ENVS.map((slug) => {
          const account = accountFor(slug);
          return {
            slug,
            label: slug.toUpperCase(),
            mockEnvironment: MOCK_ENVS.includes(slug),
            eksCluster: CLUSTERS[slug][0],
            namespace: CLUSTERS[slug][1],
            tone: MOCK_ENVS.includes(slug) ? 'mock' : 'promotion',
            awsAccountId: account.id,
            awsAccountLabel: account.label,
            awsRegion: account.region,
          };
        }),
      );
    }

    if (path === '/api/repositories' && req.method === 'GET') {
      return json(res, 200, repositories);
    }

    if (path === '/api/repositories' && req.method === 'POST') {
      const body = await readBody(req);
      if (!body.serviceName || repositories.some((r) => r.serviceName === body.serviceName)) {
        return json(res, 400, { title: 'Invalid request', detail: `Service '${body.serviceName}' is already registered or missing.` });
      }
      const created = {
        id: uid(),
        serviceName: body.serviceName,
        architectureType: body.architectureType || 'MICROSERVICE',
        githubRepoUrl: body.githubRepoUrl,
        defaultBranch: body.defaultBranch || 'main',
        helmValuesPathPattern: body.helmValuesPathPattern,
        imageRepository: body.imageRepository,
        argoAppPrefix: body.serviceName,
        teamOwner: body.teamOwner || null,
        servicePort: body.servicePort || 8080,
        healthCheckPath: body.healthCheckPath || '/actuator/health',
        registeredAt: now(),
      };
      repositories.push(created);
      return json(res, 201, created);
    }

    if (segments[1] === 'repositories' && segments.length === 4 && segments[3] === 'helm-values') {
      const service = decodeURIComponent(segments[2]);
      const r = repositories.find((x) => x.serviceName === service);
      if (!r) return json(res, 400, { detail: `Service '${service}' is not registered.` });
      const ing = ingressFor(service, env);
      const running = latestRunning(service, env);
      return json(res, 200, {
        serviceName: service,
        architectureType: r.architectureType,
        environment: env,
        resolvedPath: r.helmValuesPathPattern.replace('{service}', r.serviceName).replace('{env}', env),
        branch: r.defaultBranch,
        rawYaml: helmYaml(service, env, ing?.host, ing?.path, ing?.certificateArn, ing?.annotations || {}),
        imageRepository: r.imageRepository,
        imageTag: running?.tag || '',
        ingressEnabled: Boolean(ing),
        ingressHost: ing?.host || null,
        certificateArn: ing?.certificateArn || null,
      });
    }

    if (segments[1] === 'repositories' && segments.length === 3 && req.method === 'DELETE') {
      const id = segments[2];
      const index = repositories.findIndex((r) => r.id === id);
      if (index >= 0) repositories.splice(index, 1);
      return json(res, 204);
    }

    if (path === '/api/services' && req.method === 'GET') {
      return json(res, 200, repositories.map((r) => dashboard(r, env)));
    }

    if (segments[1] === 'services' && segments[2] === 'rollback' && req.method === 'POST') {
      const body = await readBody(req);
      const r = repositories.find((x) => x.serviceName === body.serviceName);
      if (!r) return json(res, 400, { detail: 'Unknown service' });
      const list = imagesFor(r.serviceName, body.environment);
      const previous = latestRunning(r.serviceName, body.environment)?.tag || 'none';
      const updated = list.map((img) => ({ ...img, currentlyRunning: img.tag === body.targetImageTag }));
      if (!updated.some((img) => img.currentlyRunning)) {
        updated.unshift({
          tag: body.targetImageTag,
          digest: null,
          fullImageRef: `jfrog.example.com/docker-local/${r.serviceName}:${body.targetImageTag}`,
          pushedAt: now(),
          gitCommitSha: null,
          author: 'ArgoCD rollback',
          workflowRunUrl: null,
          currentlyRunning: true,
        });
      }
      images.set(key(r.serviceName, body.environment), updated.slice(0, 5));
      return json(res, 200, {
        serviceName: r.serviceName,
        environment: body.environment,
        previousTag: previous,
        rolledBackToTag: body.targetImageTag,
        gitCommitSha: `${(Math.abs(hash(r.serviceName + body.targetImageTag + Math.random())) % 0xfffffff).toString(16)}c0ffee`,
        helmValuesFile: r.helmValuesPathPattern.replace('{env}', body.environment),
        argoSyncStatus: 'OutOfSync → sync requested',
        timestamp: now(),
      });
    }

    if (segments[1] === 'services' && segments.length >= 3) {
      const service = decodeURIComponent(segments[2]);
      const r = repositories.find((x) => x.serviceName === service);
      if (!r) return json(res, 404, { detail: `Service '${service}' is not registered.` });
      if (segments.length === 3) return json(res, 200, dashboard(r, env));
      if (segments[3] === 'images') return json(res, 200, imagesFor(service, env));
      if (segments[3] === 'health') {
        const healthPath = url.searchParams.get('healthPath') || r.healthCheckPath || '/actuator/health';
        const up = !noImage(service, env);
        const seed = Math.abs(hash(service + env));
        return json(res, 200, {
          serviceName: service,
          environment: env,
          url: `http://${service}.${CLUSTERS[env][1]}.svc.cluster.local:${r.servicePort}${healthPath}`,
          healthPath,
          httpStatus: up ? 200 : 0,
          status: up ? 'UP' : 'UNREACHABLE',
          latencyMs: up ? 9 + (seed % 48) : 3000,
          albHealthy: up,
          checkedAt: now(),
          detail: up
            ? '{"status":"UP","components":{"db":{"status":"UP"},"diskSpace":{"status":"UP"},"ping":{"status":"UP"},"readinessState":{"status":"UP"}}}'
            : 'No ready endpoints — the deployment has no running pods, so the ALB target group would be marked unhealthy.',
          albHealthCheck: {
            'alb.ingress.kubernetes.io/healthcheck-path': healthPath,
            'alb.ingress.kubernetes.io/healthcheck-interval-seconds': '15',
            'alb.ingress.kubernetes.io/healthcheck-timeout-seconds': '5',
            'alb.ingress.kubernetes.io/healthy-threshold-count': '2',
            'alb.ingress.kubernetes.io/unhealthy-threshold-count': '3',
            'alb.ingress.kubernetes.io/success-codes': '200-399',
            'alb.ingress.kubernetes.io/healthcheck-protocol': 'HTTP',
          },
        });
      }
    }

    if (path === '/api/ingress' && req.method === 'GET') {
      const list = Array.from(ingresses.entries())
        .filter(([k]) => k.endsWith(`|${env}`))
        .map(([, value]) => value)
        .sort((a, b) => a.serviceName.localeCompare(b.serviceName));
      return json(res, 200, list);
    }

    if (segments[1] === 'ingress' && segments.length === 3) {
      const service = decodeURIComponent(segments[2]);
      if (req.method === 'GET') {
        const ing = ingressFor(service, env);
        return ing ? json(res, 200, ing) : json(res, 204);
      }
      if (req.method === 'PUT') {
        const body = await readBody(req);
        if (!body.host || !body.host.includes('.')) {
          return json(res, 400, { title: 'Validation failed', detail: 'host: enter a fully qualified hostname' });
        }
        const state = buildIngress(service, body.environment || env, body.host, body.path, body.groupName || `${service}-${body.environment || env}`, body.certificateArn, body.scheme || 'internal');
        ingresses.set(key(service, state.environment), state);
        return json(res, 200, state);
      }
      if (req.method === 'DELETE') {
        ingresses.delete(key(service, env));
        return json(res, 204);
      }
    }

    if (path === '/api/certificates' && req.method === 'GET') {
      return json(res, 200, certificates.get(env) || []);
    }

    if (path === '/api/certificates' && req.method === 'POST') {
      const body = await readBody(req);
      const created = {
        certificateArn: `${ACM}/${Math.random().toString(16).slice(2, 14)}`,
        domainName: body.domainName,
        subjectAlternativeNames: body.subjectAlternativeNames?.length ? body.subjectAlternativeNames : [body.domainName],
        status: 'PENDING_VALIDATION',
        environment: body.environment,
        inUseByAlb: null,
        issuedAt: null,
        notAfter: daysFromNow(365),
        awsAccountId: accountFor(body.environment).id,
        dnsValidationRecords: [
          {
            domainName: body.domainName,
            recordName: `_${Math.random().toString(16).slice(2, 22)}.${body.domainName}.`,
            recordType: 'CNAME',
            recordValue: `_${Math.random().toString(16).slice(2, 26)}.acm-validations.aws.`,
            validationStatus: 'PENDING_VALIDATION',
          },
        ],
      };
      const list = certificates.get(body.environment) || [];
      certificates.set(body.environment, [created, ...list]);
      return json(res, 201, created);
    }

    if (path === '/api/eks/clusters') {
      return json(res, 200, [
        cluster('eks-dev-sandbox', '1.31', 'https://B1C2D3E4F5.gr7.af-south-1.eks.amazonaws.com', 'eks.12', 'nonprod'),
        cluster('eks-nonprod-cluster', '1.30', 'https://A9B8C7D6E5.gr7.af-south-1.eks.amazonaws.com', 'eks.11', 'nonprod'),
        cluster('eks-preprod-cluster', '1.30', 'https://F1E2D3C4B5.gr7.af-south-1.eks.amazonaws.com', 'eks.11', 'nonprod'),
        cluster('eks-prod-cluster', '1.29', 'https://Z9Y8X7W6V5.gr7.af-south-1.eks.amazonaws.com', 'eks.10', 'prod'),
      ]);
    }

    if (path === '/api/pipelines') {
      return json(res, 200, pipelines(env));
    }

    return json(res, 404, { detail: `No mock route for ${req.method} ${path}` });
  } catch (err) {
    return json(res, 500, { detail: err.message });
  }
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`EKS DevOps API preview harness listening on http://0.0.0.0:${PORT} (8 environments)`);
});
