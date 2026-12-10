import { computed, inject, Injectable, signal } from '@angular/core';
import { ApiService } from './api.service';
import { EnvironmentInfo } from './models';

const AWS = { nonprod: { id: '222222222222', label: 'nonprod' }, prod: { id: '333333333333', label: 'prod' } };

const FALLBACK_ENVIRONMENTS: EnvironmentInfo[] = [
  { slug: 'dev', label: 'DEV', mockEnvironment: true, eksCluster: 'eks-dev-sandbox', namespace: 'dev-ns', tone: 'mock', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'dev-1', label: 'DEV-1', mockEnvironment: true, eksCluster: 'eks-dev-sandbox', namespace: 'dev-1-ns', tone: 'mock', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'dev-2', label: 'DEV-2', mockEnvironment: true, eksCluster: 'eks-dev-sandbox', namespace: 'dev-2-ns', tone: 'mock', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'dev-3', label: 'DEV-3', mockEnvironment: true, eksCluster: 'eks-dev-sandbox', namespace: 'dev-3-ns', tone: 'mock', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'sit', label: 'SIT', mockEnvironment: false, eksCluster: 'eks-nonprod-cluster', namespace: 'sit-ns', tone: 'promotion', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'uat', label: 'UAT', mockEnvironment: false, eksCluster: 'eks-nonprod-cluster', namespace: 'uat-ns', tone: 'promotion', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'hotfix', label: 'HOTFIX', mockEnvironment: false, eksCluster: 'eks-preprod-cluster', namespace: 'hotfix-ns', tone: 'promotion', awsAccountId: AWS.nonprod.id, awsAccountLabel: AWS.nonprod.label, awsRegion: 'af-south-1' },
  { slug: 'prod', label: 'PROD', mockEnvironment: false, eksCluster: 'eks-prod-cluster', namespace: 'prod-ns', tone: 'promotion', awsAccountId: AWS.prod.id, awsAccountLabel: AWS.prod.label, awsRegion: 'af-south-1' },
];

@Injectable({ providedIn: 'root' })
export class EnvironmentStore {
  private readonly api = inject(ApiService);
  private readonly storageKey = 'eks-portal.environment';

  readonly environments = signal<EnvironmentInfo[]>(FALLBACK_ENVIRONMENTS);
  readonly selected = signal<string>(this.readStored());
  readonly version = signal(0);

  readonly mockEnvironments = computed(() => this.environments().filter((e) => e.mockEnvironment));
  readonly promotionEnvironments = computed(() => this.environments().filter((e) => !e.mockEnvironment));
  readonly current = computed<EnvironmentInfo>(
    () => this.environments().find((e) => e.slug === this.selected()) ?? this.environments()[0],
  );
  readonly isProduction = computed(() => this.selected() === 'prod');

  constructor() {
    this.api.environments().subscribe({
      next: (envs) => {
        if (envs?.length) {
          this.environments.set(envs);
        }
      },
      error: () => this.environments.set(FALLBACK_ENVIRONMENTS),
    });
  }

  refresh(): void {
    this.version.update((v) => v + 1);
  }

  select(slug: string): void {
    this.selected.set(slug);
    try {
      localStorage.setItem(this.storageKey, slug);
    } catch {
      /* storage may be unavailable */
    }
  }

  private readStored(): string {
    try {
      return localStorage.getItem(this.storageKey) ?? 'dev';
    } catch {
      return 'dev';
    }
  }
}
