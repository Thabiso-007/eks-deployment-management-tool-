import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { forkJoin, of } from 'rxjs';
import { catchError, map } from 'rxjs/operators';
import { ApiService } from '../../core/api.service';
import { EnvironmentStore } from '../../core/environment.store';
import { EksCluster, EnvironmentInfo } from '../../core/models';
import { IconComponent } from '../../shared/icon';
import { StatusPillComponent } from '../../shared/status-pill';

interface EnvStats {
  running: number;
  total: number;
  certificates: number;
  pending: number;
}

@Component({
  selector: 'app-environments',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, StatusPillComponent],
  templateUrl: './environments.page.html',
  styleUrl: './environments.page.scss',
})
export class EnvironmentsPage {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);

  protected readonly stats = signal<Record<string, EnvStats>>({});
  protected readonly clusters = signal<EksCluster[]>([]);
  protected readonly loading = signal(true);

  constructor() {
    this.load();
    this.api.clusters().subscribe({
      next: (clusters) => this.clusters.set(clusters),
      error: () => this.clusters.set([]),
    });
  }

  protected load(): void {
    this.loading.set(true);
    const requests = this.store.environments().map((env) =>
      forkJoin({
        services: this.api.services(env.slug).pipe(catchError(() => of([]))),
        certificates: this.api.certificates(env.slug).pipe(catchError(() => of([]))),
      }).pipe(
        map(({ services, certificates }) => ({
          slug: env.slug,
          stats: {
            running: services.filter((s) => s.hasRunningImage).length,
            total: services.length,
            certificates: certificates.filter((c) => c.status === 'ISSUED').length,
            pending: certificates.filter((c) => c.status === 'PENDING_VALIDATION').length,
          } as EnvStats,
        })),
      ),
    );

    forkJoin(requests).subscribe({
      next: (rows) => {
        const record: Record<string, EnvStats> = {};
        rows.forEach((row) => (record[row.slug] = row.stats));
        this.stats.set(record);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
  }

  protected statsFor(slug: string): EnvStats {
    return this.stats()[slug] ?? { running: 0, total: 0, certificates: 0, pending: 0 };
  }

  protected envsForCluster(clusterName: string): string {
    const matches = this.store.environments().filter((env) => env.eksCluster === clusterName);
    return matches.length === 0 ? '—' : matches.map((env) => env.label).join(' · ');
  }

  protected select(env: EnvironmentInfo): void {
    this.store.select(env.slug);
  }
}
