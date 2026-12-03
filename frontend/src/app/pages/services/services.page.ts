import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { EnvironmentStore } from '../../core/environment.store';
import { AlbIngressState, ArchitectureType, ServiceDashboard } from '../../core/models';
import { IconComponent } from '../../shared/icon';
import { RollbackDialogComponent } from '../../shared/rollback-dialog';
import { StatusPillComponent } from '../../shared/status-pill';
import { TimeAgoPipe } from '../../shared/time-ago.pipe';

@Component({
  selector: 'app-services',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    FormsModule,
    RouterLink,
    IconComponent,
    StatusPillComponent,
    RollbackDialogComponent,
    TimeAgoPipe,
  ],
  templateUrl: './services.page.html',
  styleUrl: './services.page.scss',
})
export class ServicesPage {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);

  protected readonly services = signal<ServiceDashboard[]>([]);
  protected readonly ingresses = signal<AlbIngressState[]>([]);
  protected readonly loading = signal(true);
  protected readonly search = signal('');
  protected readonly typeFilter = signal<'ALL' | ArchitectureType>('ALL');
  protected readonly statusFilter = signal<'ALL' | 'RUNNING' | 'MISSING' | 'DRIFT'>('ALL');
  protected readonly rollbackFor = signal<ServiceDashboard | null>(null);

  protected readonly filtered = computed(() => {
    const term = this.search().trim().toLowerCase();
    return this.services().filter((service) => {
      const matchesTerm = !term || service.serviceName.toLowerCase().includes(term);
      const matchesType = this.typeFilter() === 'ALL' || service.architectureType === this.typeFilter();
      const matchesStatus =
        this.statusFilter() === 'ALL' ||
        (this.statusFilter() === 'RUNNING' && service.hasRunningImage) ||
        (this.statusFilter() === 'MISSING' && !service.hasRunningImage) ||
        (this.statusFilter() === 'DRIFT' && service.argoSyncStatus !== 'Synced');
      return matchesTerm && matchesType && matchesStatus;
    });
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
      next: (list) => this.ingresses.set(list),
      error: () => this.ingresses.set([]),
    });
  }

  protected ingressFor(name: string): AlbIngressState | undefined {
    return this.ingresses().find((i) => i.serviceName === name);
  }

  protected typeLabel(type: ArchitectureType): string {
    return type === 'MONOLITH' ? 'monolith' : type.toLowerCase();
  }

  protected setSearch(value: string): void {
    this.search.set(value);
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
}
