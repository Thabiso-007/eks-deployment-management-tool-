import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { ApiService } from './core/api.service';
import { EnvironmentStore } from './core/environment.store';
import { PortalConfig } from './core/models';
import { IconComponent } from './shared/icon';
import { ToastHostComponent } from './shared/toast-host';

interface NavItem {
  label: string;
  path: string;
  icon:
    | 'terminal'
    | 'overview'
    | 'services'
    | 'networking'
    | 'repositories'
    | 'delivery'
    | 'environments';
  hint?: string;
}

@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, IconComponent, ToastHostComponent],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  protected readonly store = inject(EnvironmentStore);
  private readonly api = inject(ApiService);

  protected readonly config = signal<PortalConfig | null>(null);
  protected readonly menuOpen = signal(false);

  protected readonly platformNav: NavItem[] = [
    { label: 'Overview', path: '/overview', icon: 'overview' },
    { label: 'Services', path: '/services', icon: 'services', hint: 'images & rollback' },
    { label: 'Ingress & TLS', path: '/networking', icon: 'networking', hint: 'ALB + ACM' },
    { label: 'Delivery', path: '/delivery', icon: 'delivery', hint: 'Actions + ArgoCD' },
  ];

  protected readonly docsPath = '/swagger-ui/index.html';

  protected readonly configNav: NavItem[] = [
    { label: 'Repositories', path: '/repositories', icon: 'repositories' },
    { label: 'Environments', path: '/environments', icon: 'environments' },
  ];

  constructor() {
    this.api.config().subscribe({
      next: (cfg) => this.config.set(cfg),
      error: () => this.config.set(null),
    });
  }

  protected selectEnvironment(slug: string): void {
    this.store.select(slug);
    this.menuOpen.set(false);
  }

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }
}
