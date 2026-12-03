import { ChangeDetectionStrategy, Component, computed, effect, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { EnvironmentStore } from '../../core/environment.store';
import {
  AcmCertificate,
  ActuatorHealth,
  AlbIngressState,
  ContainerImage,
  HelmValuesInspect,
  PipelineStatus,
  RegisteredRepository,
  ServiceDashboard,
} from '../../core/models';
import { ToastService } from '../../core/toast.service';
import { DaysUntilPipe } from '../../shared/days-until.pipe';
import { IconComponent } from '../../shared/icon';
import { ImageTimelineComponent } from '../../shared/image-timeline';
import { RollbackDialogComponent } from '../../shared/rollback-dialog';
import { StatusPillComponent } from '../../shared/status-pill';
import { TimeAgoPipe } from '../../shared/time-ago.pipe';

type Tab = 'images' | 'ingress' | 'helm' | 'pipelines';

interface IngressDraft {
  host: string;
  path: string;
  scheme: string;
  targetType: string;
  certificateArn: string;
  sslPolicy: string;
  groupName: string;
  healthcheckPath: string;
  wafAclArn: string;
  triggerArgoSync: boolean;
}

interface CertificateDraft {
  domainName: string;
  sans: string;
  autoInject: boolean;
  route53: boolean;
}

@Component({
  selector: 'app-service-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    FormsModule,
    RouterLink,
    IconComponent,
    StatusPillComponent,
    ImageTimelineComponent,
    RollbackDialogComponent,
    TimeAgoPipe,
    DaysUntilPipe,
  ],
  templateUrl: './service-detail.page.html',
  styleUrl: './service-detail.page.scss',
})
export class ServiceDetailPage implements OnInit {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  protected readonly serviceName = signal('');
  protected readonly dashboard = signal<ServiceDashboard | null>(null);
  protected readonly images = signal<ContainerImage[]>([]);
  protected readonly ingress = signal<AlbIngressState | null>(null);
  protected readonly certificates = signal<AcmCertificate[]>([]);
  protected readonly helm = signal<HelmValuesInspect | null>(null);
  protected readonly pipelines = signal<PipelineStatus[]>([]);
  protected readonly repositories = signal<RegisteredRepository[]>([]);
  protected readonly loading = signal(true);
  protected readonly tab = signal<Tab>('images');
  protected readonly rollbackTag = signal<string | null>(null);
  protected readonly dialogOpen = signal(false);
  protected readonly saving = signal(false);
  protected readonly ingressError = signal<string | null>(null);
  protected readonly certBusy = signal(false);
  protected readonly certResult = signal<AcmCertificate | null>(null);
  protected readonly health = signal<ActuatorHealth | null>(null);
  protected readonly healthBusy = signal(false);
  protected readonly healthPathPresets = [
    { label: 'actuator health', path: '/actuator/health' },
    { label: 'liveness', path: '/actuator/health/liveness' },
    { label: 'readiness', path: '/actuator/health/readiness' },
    { label: 'root', path: '/' },
  ];
  protected readonly copied = signal(false);

  protected readonly repo = computed(() =>
    this.repositories().find((repo) => repo.serviceName === this.serviceName()) ?? null,
  );

  protected readonly certificateOptions = computed(() =>
    this.certificates().filter((cert) => cert.status === 'ISSUED'),
  );

  protected readonly ingressAnnotations = computed(() => {
    const item = this.ingress();
    return item ? Object.entries(item.annotations) : [];
  });

  protected draft = signal<IngressDraft>({
    host: '',
    path: '/',
    scheme: 'internal',
    targetType: 'ip',
    certificateArn: '',
    sslPolicy: 'ELBSecurityPolicy-TLS13-1-2-2021-06',
    groupName: '',
    healthcheckPath: '/actuator/health',
    wafAclArn: '',
    triggerArgoSync: true,
  });

  protected certDraft = signal<CertificateDraft>({
    domainName: '',
    sans: '',
    autoInject: true,
    route53: true,
  });

  constructor() {
    this.route.paramMap.subscribe((params) => this.serviceName.set(params.get('serviceName') ?? ''));
    this.route.queryParamMap.subscribe((params) => {
      const requested = params.get('tab') as Tab | null;
      if (requested && ['images', 'ingress', 'helm', 'pipelines'].includes(requested)) {
        this.tab.set(requested);
      }
    });

    effect(() => {
      const name = this.serviceName();
      const environment = this.store.selected();
      this.store.version();
      if (name) {
        this.load(name, environment);
      }
    });
  }

  ngOnInit(): void {
    /* inputs come from the route subscription above */
  }

  protected load(name: string, environment: string): void {
    this.loading.set(true);
    this.api.service(name, environment).subscribe({
      next: (dashboard) => {
        this.dashboard.set(dashboard);
        this.images.set(dashboard.recentImages);
        this.loading.set(false);
        this.prefillIngress(dashboard);
      },
      error: () => this.loading.set(false),
    });

    this.api.images(name, environment).subscribe({
      next: (images) => this.images.set(images),
      error: () => undefined,
    });

    this.api.ingress(name, environment).subscribe({
      next: (response) => {
        const ingress = response ?? null;
        if (!ingress) {
          this.ingress.set(null);
          return;
        }
        this.ingress.set(ingress);
        this.draft.update((draft) => ({
          ...draft,
          host: ingress.host,
          path: ingress.path,
          scheme: ingress.scheme,
          targetType: ingress.targetType,
          certificateArn: ingress.certificateArn ?? '',
          sslPolicy: ingress.sslPolicy,
          groupName: ingress.groupName ?? '',
          healthcheckPath: ingress.healthcheckPath,
        }));
      },
      error: () => this.ingress.set(null),
    });

    this.api.certificates(environment).subscribe({
      next: (certs) => this.certificates.set(certs),
      error: () => this.certificates.set([]),
    });

    this.api.helmValues(name, environment).subscribe({
      next: (helm) => this.helm.set(helm),
      error: () => this.helm.set(null),
    });

    this.api.repositories().subscribe({
      next: (repos) => this.repositories.set(repos),
      error: () => this.repositories.set([]),
    });

    this.runHealth();

    this.api.pipelines(environment).subscribe({
      next: (pipelines) => this.pipelines.set(pipelines.filter((p) => p.serviceName === name)),
      error: () => this.pipelines.set([]),
    });
  }

  private prefillIngress(dashboard: ServiceDashboard): void {
    const current = this.ingress();
    if (current) return;
    const env = dashboard.environment;
    const baseHost = dashboard.serviceName.replace(/_/g, '-');
    this.draft.update((draft) => ({
      ...draft,
      host: draft.host || `${baseHost}.${env === 'prod' ? '' : env + '.'}enterprise.io`,
      scheme: env === 'prod' || env === 'uat' || env === 'sit' ? 'internet-facing' : 'internal',
      groupName: draft.groupName || `${dashboard.serviceName}-${env}`,
      healthcheckPath: '/actuator/health',
    }));
  }

  protected setTab(tab: Tab): void {
    this.tab.set(tab);
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected patch<K extends keyof IngressDraft>(key: K, value: IngressDraft[K]): void {
    this.draft.update((draft) => ({ ...draft, [key]: value }));
  }

  protected patchCert<K extends keyof CertificateDraft>(key: K, value: CertificateDraft[K]): void {
    this.certDraft.update((draft) => ({ ...draft, [key]: value }));
  }

  protected saveIngress(): void {
    const draft = this.draft();
    if (!draft.host || !draft.host.includes('.')) {
      this.ingressError.set('Enter a fully qualified host, e.g. payments.dev.enterprise.io');
      return;
    }
    this.ingressError.set(null);
    this.saving.set(true);
    this.api
      .upsertIngress({
        serviceName: this.serviceName(),
        environment: this.store.selected(),
        host: draft.host.trim(),
        path: draft.path || '/',
        scheme: draft.scheme,
        targetType: draft.targetType,
        certificateArn: draft.certificateArn || null,
        sslPolicy: draft.sslPolicy,
        groupName: draft.groupName,
        healthcheckPath: draft.healthcheckPath,
        wafAclArn: draft.wafAclArn || null,
        commitToGitHub: true,
        triggerArgoSync: draft.triggerArgoSync,
      })
      .subscribe({
        next: (state) => {
          this.saving.set(false);
          this.ingress.set(state);
          this.toast.success('Ingress written to Helm values', `${state.host} → ${state.helmValuesPath}`);
          this.api.helmValues(this.serviceName(), this.store.selected()).subscribe((helm) => this.helm.set(helm));
          this.runHealth();
        },
        error: (err) => {
          this.saving.set(false);
          this.ingressError.set(err?.error?.detail ?? 'Could not update the Helm values file.');
        },
      });
  }

  /** Runs the Spring Boot Actuator probe that the ALB target group uses for this ingress. */
  protected runHealth(): void {
    if (!this.serviceName()) {
      return;
    }
    this.healthBusy.set(true);
    const healthPath = this.draft().healthcheckPath || undefined;
    this.api.health(this.serviceName(), this.store.selected(), healthPath).subscribe({
      next: (health) => {
        this.health.set(health);
        this.healthBusy.set(false);
      },
      error: () => {
        this.healthBusy.set(false);
      },
    });
  }

  protected applyHealthPath(path: string): void {
    this.patch('healthcheckPath', path);
    this.runHealth();
  }

  protected requestCertificate(): void {
    const draft = this.certDraft();
    if (!draft.domainName.includes('.')) {
      this.toast.error('Domain required', 'Use a wildcard such as *.dev.enterprise.io');
      return;
    }
    this.certBusy.set(true);
    this.api
      .requestCertificate({
        domainName: draft.domainName.trim(),
        subjectAlternativeNames: draft.sans
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean),
        environment: this.store.selected(),
        serviceName: this.serviceName(),
        autoInjectIntoHelmValues: draft.autoInject,
        createRoute53ValidationRecords: draft.route53,
      })
      .subscribe({
        next: (cert) => {
          this.certBusy.set(false);
          this.certResult.set(cert);
          this.certificates.update((list) => [cert, ...list]);
          this.toast.success('ACM certificate requested', 'Publish the DNS validation record to finish issuance.');
        },
        error: (err) => {
          this.certBusy.set(false);
          this.toast.error('ACM request failed', err?.error?.detail ?? 'Check AWS credentials and region.');
        },
      });
  }

  protected openRollback(tag: string | null): void {
    this.rollbackTag.set(tag);
    this.dialogOpen.set(true);
  }

  protected closeRollback(): void {
    this.dialogOpen.set(false);
  }

  protected afterRollback(): void {
    this.dialogOpen.set(false);
    this.load(this.serviceName(), this.store.selected());
  }

  protected copyYaml(): void {
    const yaml = this.helm()?.rawYaml;
    if (!yaml) return;
    navigator.clipboard?.writeText(yaml).then(() => {
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 1800);
    });
  }

  protected closeCertResult(): void {
    this.certResult.set(null);
  }
}
