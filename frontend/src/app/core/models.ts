export type ArchitectureType = 'MICROSERVICE' | 'FRONTEND' | 'MONOLITH';

export interface EnvironmentInfo {
  slug: string;
  label: string;
  mockEnvironment: boolean;
  eksCluster: string;
  namespace: string;
  tone: 'mock' | 'promotion';
  /** AWS account the environment is deployed into: nonprod for dev…hotfix, a separate one for prod. */
  awsAccountId: string;
  awsAccountLabel: string;
  awsRegion: string;
}

export interface ContainerImage {
  tag: string;
  digest: string | null;
  fullImageRef: string;
  pushedAt: string;
  gitCommitSha: string | null;
  author: string | null;
  workflowRunUrl: string | null;
  currentlyRunning: boolean;
}

export interface ServiceDashboard {
  serviceName: string;
  architectureType: ArchitectureType;
  environment: string;
  mockEnvironment: boolean;
  hasRunningImage: boolean;
  statusMessage: string;
  latestRunningImage: ContainerImage | null;
  recentImages: ContainerImage[];
  desiredReplicas: number;
  readyReplicas: number;
  argoSyncStatus: string;
  argoHealthStatus: string;
}

export interface RegisteredRepository {
  id: string;
  serviceName: string;
  architectureType: ArchitectureType;
  githubRepoUrl: string;
  defaultBranch: string;
  helmValuesPathPattern: string;
  imageRepository: string;
  argoAppPrefix: string;
  teamOwner: string | null;
  servicePort: number;
  healthCheckPath: string;
  registeredAt: string;
}

export interface RegisterRepoPayload {
  serviceName: string;
  architectureType: ArchitectureType;
  githubRepoUrl: string;
  defaultBranch: string;
  helmValuesPathPattern: string;
  imageRepository: string;
  teamOwner: string;
  servicePort: number;
  healthCheckPath: string;
}

export interface AlbIngressState {
  serviceName: string;
  environment: string;
  enabled: boolean;
  ingressClassName: string;
  host: string;
  path: string;
  albDnsName: string;
  scheme: string;
  targetType: string;
  certificateArn: string | null;
  sslPolicy: string;
  groupName: string | null;
  healthcheckPath: string;
  annotations: Record<string, string>;
  helmValuesPath: string;
  helmYamlSnippet: string;
}

export interface AlbIngressConfigRequest {
  serviceName: string;
  environment: string;
  host: string;
  path: string;
  scheme: string;
  targetType: string;
  certificateArn: string | null;
  sslPolicy: string;
  groupName: string;
  healthcheckPath: string;
  wafAclArn: string | null;
  commitToGitHub: boolean;
  triggerArgoSync: boolean;
}

export interface AcmDnsValidationRecord {
  domainName: string;
  recordName: string;
  recordType: string;
  recordValue: string;
  validationStatus: string;
}

export interface AcmCertificate {
  certificateArn: string;
  domainName: string;
  subjectAlternativeNames: string[];
  status: 'ISSUED' | 'PENDING_VALIDATION' | 'EXPIRED' | 'FAILED' | string;
  environment: string;
  inUseByAlb: string | null;
  issuedAt: string | null;
  notAfter: string | null;
  /** Certificate lives in the environment's AWS account; ACM certificates cannot be shared across accounts. */
  awsAccountId: string;
  dnsValidationRecords: AcmDnsValidationRecord[];
}

export interface AcmCertificateRequest {
  domainName: string;
  subjectAlternativeNames: string[];
  environment: string;
  serviceName: string | null;
  autoInjectIntoHelmValues: boolean;
  createRoute53ValidationRecords: boolean;
}

export interface ImageRollbackRequest {
  serviceName: string;
  environment: string;
  targetImageTag: string;
  reason: string;
  triggerArgoSync: boolean;
}

export interface RollbackResult {
  serviceName: string;
  environment: string;
  previousTag: string;
  rolledBackToTag: string;
  gitCommitSha: string;
  helmValuesFile: string;
  argoSyncStatus: string;
  timestamp: string;
}

export interface HelmValuesInspect {
  serviceName: string;
  architectureType: ArchitectureType;
  environment: string;
  resolvedPath: string;
  branch: string;
  rawYaml: string;
  imageRepository: string;
  imageTag: string;
  ingressEnabled: boolean;
  ingressHost: string | null;
  certificateArn: string | null;
}

export interface PipelineStatus {
  serviceName: string;
  workflowName: string;
  branch: string;
  commitSha: string;
  status: string;
  conclusion: string;
  argoAppName: string;
  argoSyncStatus: string;
  argoHealthStatus: string;
  updatedAt: string;
  runUrl: string;
}

export interface ActuatorHealth {
  serviceName: string;
  environment: string;
  url: string;
  healthPath: string;
  httpStatus: number;
  status: string;
  latencyMs: number;
  albHealthy: boolean;
  checkedAt: string;
  detail: string;
  albHealthCheck: Record<string, string>;
}

export interface EksCluster {
  name: string;
  version: string;
  status: string;
  endpoint: string;
  arn: string;
  platformVersion: string;
  awsAccountId: string;
  awsAccountLabel: string;
}

export interface ClusterAccess {
  mode: 'in-cluster' | 'kubeconfig' | 'default-kubeconfig';
  kubeconfigPath: string;
  pinnedContext: string;
  contexts: string[];
}

export interface PortalConfig {
  awsRegion: string;
  defaultCluster: string;
  application: string;
  version: string;
  clusterAccess: ClusterAccess;
}
