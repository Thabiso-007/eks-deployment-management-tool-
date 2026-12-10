import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { ArchitectureType, RegisterRepoPayload, RegisteredRepository } from '../../core/models';
import { ToastService } from '../../core/toast.service';
import { IconComponent } from '../../shared/icon';

interface RepoDraft {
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

/**
 * Registry the pipelines push to. Override per deployment; images are read back from EKS, never from
 * the registry, so no credentials are needed here.
 */
const DEFAULT_REGISTRY_HOST = 'jfrog.example.com/docker-local';

const PRESETS = [
  { label: 'microservice · .sub/nucleus', pattern: '.sub/nucleus/{service}/charts/values-{env}.yaml' },
  { label: 'chart folder · charts/', pattern: 'charts/{service}/values-{env}.yaml' },
  { label: 'frontend · deploy/helm/', pattern: 'deploy/helm/values-{env}.yaml' },
  { label: 'monolith · deploy/legacy/', pattern: 'deploy/legacy/values-{env}.yaml' },
];

@Component({
  selector: 'app-repositories',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, RouterLink, IconComponent],
  templateUrl: './repositories.page.html',
  styleUrl: './repositories.page.scss',
})
export class RepositoriesPage {
  private readonly api = inject(ApiService);
  private readonly toast = inject(ToastService);

  protected readonly repositories = signal<RegisteredRepository[]>([]);
  protected readonly loading = signal(true);
  protected readonly saving = signal(false);
  protected readonly formOpen = signal(true);
  protected readonly confirmDelete = signal<string | null>(null);
  protected readonly presets = PRESETS;

  protected readonly draft = signal<RepoDraft>({
    serviceName: '',
    architectureType: 'MICROSERVICE',
    githubRepoUrl: '',
    defaultBranch: 'main',
    helmValuesPathPattern: '.sub/nucleus/{service}/charts/values-{env}.yaml',
    imageRepository: '',
    teamOwner: '',
    servicePort: 8080,
    healthCheckPath: '/actuator/health',
  });

  protected readonly counts = computed(() => ({
    microservices: this.repositories().filter((r) => r.architectureType === 'MICROSERVICE').length,
    frontends: this.repositories().filter((r) => r.architectureType === 'FRONTEND').length,
    monoliths: this.repositories().filter((r) => r.architectureType === 'MONOLITH').length,
  }));

  protected readonly previewEnvs = ['dev', 'dev-2', 'uat', 'prod'];

  constructor() {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api.repositories().subscribe({
      next: (repos) => {
        this.repositories.set(repos);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
  }

  protected patch<K extends keyof RepoDraft>(key: K, value: RepoDraft[K]): void {
    this.draft.update((draft) => ({ ...draft, [key]: value }));
  }

  protected applyPreset(pattern: string): void {
    this.patch('helmValuesPathPattern', pattern);
  }

  protected resolvePreview(pattern: string, env: string, service = this.draft().serviceName): string {
    const serviceName = (service || '<service>').trim();
    return (pattern || '')
      .replaceAll('{service}', serviceName)
      .replaceAll('{env}', env)
      .replaceAll('{environment}', env);
  }

  protected submit(): void {
    const draft = this.draft();
    if (!draft.serviceName.trim() || !draft.githubRepoUrl.trim() || !draft.imageRepository.trim()) {
      this.toast.error('Missing fields', 'Service name, repository URL and JFrog image repository are required.');
      return;
    }
    if (!draft.helmValuesPathPattern.includes('{env}')) {
      this.toast.error('Path pattern', 'Include the {env} token so each environment resolves to its own values file.');
      return;
    }

    this.saving.set(true);
    const payload: RegisterRepoPayload = {
      serviceName: draft.serviceName.trim().toLowerCase(),
      architectureType: draft.architectureType,
      githubRepoUrl: draft.githubRepoUrl.trim(),
      defaultBranch: draft.defaultBranch || 'main',
      helmValuesPathPattern: draft.helmValuesPathPattern.trim(),
      imageRepository: draft.imageRepository.trim(),
      teamOwner: draft.teamOwner,
      servicePort: Number(draft.servicePort) || 8080,
      healthCheckPath: draft.healthCheckPath || '/actuator/health',
    };

    this.api.registerRepository(payload).subscribe({
      next: (repo) => {
        this.saving.set(false);
        this.repositories.update((list) => [...list, repo].sort((a, b) => a.serviceName.localeCompare(b.serviceName)));
        this.toast.success('Repository registered', `${repo.serviceName} now resolves values-{env}.yaml per environment.`);
        this.draft.update((d) => ({
          ...d,
          serviceName: '',
          githubRepoUrl: '',
          imageRepository: '',
        }));
      },
      error: (err) => {
        this.saving.set(false);
        this.toast.error('Registration failed', err?.error?.detail ?? 'Service may already be registered.');
      },
    });
  }

  protected remove(repo: RegisteredRepository): void {
    this.api.deleteRepository(repo.id).subscribe({
      next: () => {
        this.repositories.update((list) => list.filter((r) => r.id !== repo.id));
        this.confirmDelete.set(null);
        this.toast.info('Repository removed', `${repo.serviceName} is no longer tracked by the portal.`);
      },
      error: () => this.toast.error('Delete failed', 'Try again in a moment.'),
    });
  }

  protected registryHost(): string {
    return DEFAULT_REGISTRY_HOST;
  }

  protected deriveImage(): void {
    const url = this.draft().githubRepoUrl;
    if (!url) return;
    const repoName = url.replace(/\.git$/, '').split('/').pop() ?? '';
    const org = url.replace(/\.git$/, '').split('/').slice(-2, -1)[0] ?? 'enterprise-org';
    this.patch('imageRepository', `${this.registryHost()}/${org}/${repoName}`);
    if (!this.draft().serviceName) {
      this.patch('serviceName', repoName);
    }
  }
}
