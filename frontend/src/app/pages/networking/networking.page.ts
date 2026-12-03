import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { EnvironmentStore } from '../../core/environment.store';
import { AcmCertificate, ActuatorHealth, AlbIngressState, RegisteredRepository } from '../../core/models';
import { ToastService } from '../../core/toast.service';
import { DaysUntilPipe } from '../../shared/days-until.pipe';
import { IconComponent } from '../../shared/icon';
import { StatusPillComponent } from '../../shared/status-pill';

@Component({
  selector: 'app-networking',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, RouterLink, IconComponent, StatusPillComponent, DaysUntilPipe, DatePipe],
  templateUrl: './networking.page.html',
  styleUrl: './networking.page.scss',
})
export class NetworkingPage {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);
  private readonly toast = inject(ToastService);

  protected readonly ingresses = signal<AlbIngressState[]>([]);
  protected readonly certificates = signal<AcmCertificate[]>([]);
  protected readonly repositories = signal<RegisteredRepository[]>([]);
  protected readonly loading = signal(true);
  protected readonly expandedCert = signal<string | null>(null);
  protected readonly requestOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly copiedHost = signal<string | null>(null);
  protected readonly health = signal<Record<string, ActuatorHealth>>({});
  protected readonly probing = signal<string | null>(null);

  protected readonly draft = signal({
    domainName: '',
    sans: '',
    serviceName: '',
    autoInject: true,
    route53: true,
  });

  protected readonly issued = computed(() => this.certificates().filter((c) => c.status === 'ISSUED'));
  protected readonly pending = computed(() =>
    this.certificates().filter((c) => c.status === 'PENDING_VALIDATION'),
  );
  protected readonly healthyTargets = computed(
    () => Object.values(this.health()).filter((probe) => probe.albHealthy).length,
  );

  protected readonly expiring = computed(() => {
    const soon = Date.now() + 45 * 86_400_000;
    return this.issued().filter((c) => c.notAfter && new Date(c.notAfter).getTime() < soon);
  });
  protected readonly servicesWithoutIngress = computed(() => {
    const configured = new Set(this.ingresses().map((i) => i.serviceName));
    return this.repositories().filter((repo) => !configured.has(repo.serviceName));
  });

  constructor() {
    effect(() => {
      const environment = this.store.selected();
      this.store.version();
      this.load(environment);
    });
  }

  protected load(environment: string): void {
    this.loading.set(true);
    this.api.ingresses(environment).subscribe({
      next: (list) => {
        this.ingresses.set(list);
        this.loading.set(false);
        this.health.set({});
        list.forEach((ingress) => this.probe(ingress.serviceName, ingress.healthcheckPath));
      },
      error: () => {
        this.ingresses.set([]);
        this.loading.set(false);
      },
    });
    this.api.certificates(environment).subscribe({
      next: (list) => this.certificates.set(list),
      error: () => this.certificates.set([]),
    });
    this.api.repositories().subscribe({
      next: (repos) => {
        this.repositories.set(repos);
        if (!this.draft().serviceName && repos.length > 0) {
          this.draft.update((d) => ({ ...d, serviceName: repos[0].serviceName }));
        }
      },
      error: () => this.repositories.set([]),
    });
  }

  /** Probes the Spring Boot Actuator endpoint that the ALB target group uses for this ingress. */
  protected probe(serviceName: string, healthPath?: string): void {
    this.probing.set(serviceName);
    this.api.health(serviceName, this.store.selected(), healthPath).subscribe({
      next: (probe) => {
        this.health.update((state) => ({ ...state, [serviceName]: probe }));
        this.probing.set(null);
      },
      error: () => this.probing.set(null),
    });
  }

  protected probeFor(serviceName: string): ActuatorHealth | null {
    return this.health()[serviceName] ?? null;
  }

  protected toggleCert(arn: string): void {
    this.expandedCert.set(this.expandedCert() === arn ? null : arn);
  }

  protected patch<K extends keyof CertDraft>(key: K, value: CertDraft[K]): void {
    this.draft.update((draft) => ({ ...draft, [key]: value }));
  }

  protected copyHost(host: string): void {
    navigator.clipboard?.writeText(host).then(() => {
      this.copiedHost.set(host);
      setTimeout(() => this.copiedHost.set(null), 1600);
    });
  }

  protected requestCertificate(): void {
    const draft = this.draft();
    if (!draft.domainName.includes('.')) {
      this.toast.error('Domain required', 'Enter a domain such as *.uat.enterprise.io');
      return;
    }
    this.busy.set(true);
    this.api
      .requestCertificate({
        domainName: draft.domainName.trim(),
        subjectAlternativeNames: draft.sans
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean),
        environment: this.store.selected(),
        serviceName: draft.serviceName || null,
        autoInjectIntoHelmValues: draft.autoInject,
        createRoute53ValidationRecords: draft.route53,
      })
      .subscribe({
        next: (cert) => {
          this.busy.set(false);
          this.certificates.update((list) => [cert, ...list]);
          this.requestOpen.set(false);
          this.expandedCert.set(cert.certificateArn);
          this.toast.success('Certificate requested', `${cert.domainName} is pending DNS validation`);
          this.draft.update((d) => ({ ...d, domainName: '', sans: '' }));
        },
        error: (err) => {
          this.busy.set(false);
          this.toast.error('ACM request failed', err?.error?.detail ?? 'Check AWS credentials.');
        },
      });
  }
}

interface CertDraft {
  domainName: string;
  sans: string;
  serviceName: string;
  autoInject: boolean;
  route53: boolean;
}
