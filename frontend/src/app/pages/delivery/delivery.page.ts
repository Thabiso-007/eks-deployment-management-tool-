import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { EnvironmentStore } from '../../core/environment.store';
import { PipelineStatus } from '../../core/models';
import { IconComponent } from '../../shared/icon';
import { StatusPillComponent } from '../../shared/status-pill';
import { TimeAgoPipe } from '../../shared/time-ago.pipe';

@Component({
  selector: 'app-delivery',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, IconComponent, StatusPillComponent, TimeAgoPipe],
  templateUrl: './delivery.page.html',
  styleUrl: './delivery.page.scss',
})
export class DeliveryPage {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);

  protected readonly pipelines = signal<PipelineStatus[]>([]);
  protected readonly loading = signal(true);

  protected readonly successful = computed(
    () => this.pipelines().filter((p) => p.conclusion === 'success').length,
  );
  protected readonly failing = computed(
    () => this.pipelines().filter((p) => p.conclusion === 'failure').length,
  );
  protected readonly synced = computed(() => this.pipelines().filter((p) => p.argoSyncStatus === 'Synced').length);
  protected readonly outOfSync = computed(
    () => this.pipelines().filter((p) => p.argoSyncStatus !== 'Synced').length,
  );
  protected readonly successRate = computed(() => {
    const total = this.pipelines().length;
    return total === 0 ? 0 : Math.round((this.successful() / total) * 100);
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
    this.api.pipelines(environment).subscribe({
      next: (pipelines) => {
        this.pipelines.set(pipelines);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
  }
}
