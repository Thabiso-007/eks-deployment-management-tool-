import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { EnvironmentStore } from '../../core/environment.store';
import { AcmCertificate, AlbIngressState, ServiceDashboard } from '../../core/models';
import { ImageTimelineComponent } from '../../shared/image-timeline';
import { IconComponent } from '../../shared/icon';
import { RollbackDialogComponent } from '../../shared/rollback-dialog';
import { StatusPillComponent } from '../../shared/status-pill';
import { TimeAgoPipe } from '../../shared/time-ago.pipe';

@Component({
  selector: 'app-overview',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    IconComponent,
    StatusPillComponent,
    ImageTimelineComponent,
    RollbackDialogComponent,
    TimeAgoPipe,
  ],
  templateUrl: './overview.page.html',
  styleUrl: './overview.page.scss',
})
export class OverviewPage {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);

  protected readonly services = signal<ServiceDashboard[]>([]);
  protected readonly ingresses = signal<AlbIngressState[]>([]);
  protected readonly certificates = signal<AcmCertificate[]>([]);
  protected readonly loading = signal(true);
  protected readonly rollbackFor = signal<ServiceDashboard | null>(null);

  protected readonly runningCount = computed(() => this.services().filter((s) => s.hasRunningImage).length);
  protected readonly missingCount = computed(() => this.services().filter((s) => !s.hasRunningImage).length);
  protected readonly driftCount = computed(
    () => this.services().filter((s) => s.argoSyncStatus !== 'Synced').length,
  );
  protected readonly issuedCerts = computed(
    () => this.certificates().filter((c) => c.status === 'ISSUED').length,
  );
  protected readonly expiringCerts = computed(() => {
    const soon = Date.now() + 45 * 86_400_000;
    return this.certificates().filter(
      (c) => c.status === 'ISSUED' && c.notAfter && new Date(c.notAfter).getTime() < soon,
    );
  });
  protected readonly pendingCerts = computed(
    () => this.certificates().filter((c) => c.status === 'PENDING_VALIDATION').length,
  );

  protected readonly attention = computed(() => {
    const items: { kind: string; title: string; detail: string; href: string }[] = [];
    for (const service of this.services()) {
      if (!service.hasRunningImage) {
        items.push({
          kind: 'missing-image',
          title: `${service.serviceName} has no running image`,
          detail: 'Helm values tag is empty or the deployment has not been rolled out yet.',
          href: `/services/${service.serviceName}`,
        });
      } else if (service.argoSyncStatus !== 'Synced') {
        items.push({
          kind: 'drift',
          title: `${service.serviceName} is ${service.argoSyncStatus}`,
          detail: 'Cluster state diverged from the Git values for this environment.',
          href: `/services/${service.serviceName}`,
        });
      }
    }
    for (const cert of this.certificates()) {
      if (cert.status === 'EXPIRED') {
        items.push({
          kind: 'cert',
          title: `Certificate for ${cert.domainName} has expired`,
          detail: 'Renew the ACM certificate before the ALB starts rejecting TLS traffic.',
          href: '/networking',
        });
      } else if (cert.status === 'PENDING_VALIDATION') {
        items.push({
          kind: 'cert',
          title: `${cert.domainName} is awaiting DNS validation`,
          detail: 'Publish the CNAME validation record, or let the portal create it in Route 53.',
          href: '/networking',
        });
      }
    }
    return items.slice(0, 5);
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
    this.api.services(environment).subscribe({
      next: (services) => {
        this.services.set(services);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
    this.api.ingresses(environment).subscribe({
      next: (ingresses) => this.ingresses.set(ingresses),
      error: () => this.ingresses.set([]),
    });
    this.api.certificates(environment).subscribe({
      next: (certs) => this.certificates.set(certs),
      error: () => this.certificates.set([]),
    });
  }

  protected openRollback(service: ServiceDashboard): void {
    this.rollbackFor.set(service);
  }

  protected closeRollback(): void {
    this.rollbackFor.set(null);
  }

  protected afterRollback(): void {
    this.rollbackFor.set(null);
    this.load(this.store.selected());
  }

  protected ingressFor(serviceName: string): AlbIngressState | undefined {
    return this.ingresses().find((i) => i.serviceName === serviceName);
  }
}
