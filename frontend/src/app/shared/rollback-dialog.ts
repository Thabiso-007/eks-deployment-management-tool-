import { ChangeDetectionStrategy, Component, HostListener, inject, input, OnInit, output, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { ContainerImage, RollbackResult, ServiceDashboard } from '../core/models';
import { ToastService } from '../core/toast.service';
import { IconComponent } from './icon';

@Component({
  selector: 'app-rollback-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, IconComponent, DatePipe],
  template: `
    <div class="overlay" (click)="close()">
      <section class="dialog" role="dialog" aria-modal="true" aria-labelledby="rollback-title" (click)="$event.stopPropagation()">
        <header class="dialog__head">
          <div class="row">
            <span class="dialog__mark"><app-icon name="rollback" [size]="15" /></span>
            <div class="stack">
              <h2 id="rollback-title" class="dialog__title">Roll back {{ service().serviceName }}</h2>
              <p class="muted" style="font-size:12px">
                {{ environment() }} · re-points <span class="mono">{{ helmPath() }}</span> and lets ArgoCD reconcile
              </p>
            </div>
          </div>
          <button class="btn btn--ghost btn--sm" (click)="close()" aria-label="Close">
            <app-icon name="close" [size]="14" />
          </button>
        </header>

        @if (result(); as done) {
          <div class="dialog__body">
            <div class="result">
              <span class="result__icon"><app-icon name="check" [size]="18" /></span>
              <div class="stack">
                <strong>Rollback committed</strong>
                <span class="muted" style="font-size:12.5px">
                  {{ service().serviceName }} moved from <span class="mono">{{ done.previousTag }}</span> to
                  <span class="mono">{{ done.rolledBackToTag }}</span>.
                </span>
              </div>
            </div>
            <dl class="kv">
              <div><dt>Commit</dt><dd class="mono">{{ done.gitCommitSha }}</dd></div>
              <div><dt>Values file</dt><dd class="mono">{{ done.helmValuesFile }}</dd></div>
              <div><dt>ArgoCD</dt><dd>{{ done.argoSyncStatus }}</dd></div>
            </dl>
          </div>
          <footer class="dialog__foot">
            <span class="muted" style="font-size:11.5px">Deployment history is preserved in the GitHub commit trail.</span>
            <button class="btn btn--primary" (click)="close()">Done</button>
          </footer>
        } @else {
          <div class="dialog__body">
            <div class="field">
              <span class="field__label">Choose a target build (last 5 published images)</span>
              @if (images().length === 0) {
                <div class="empty">
                  <app-icon name="alert" [size]="18" />
                  <span class="empty__title">No images available</span>
                  <span class="empty__hint">
                    GitHub Actions has not pushed an image for this environment, so there is nothing to roll back to.
                  </span>
                </div>
              } @else {
                <div class="options">
                  @for (image of images(); track image.tag) {
                    <label class="option" [class.option--selected]="target() === image.tag">
                      <input type="radio" name="targetTag" [value]="image.tag" [checked]="target() === image.tag"
                             (change)="target.set(image.tag)" />
                      <span class="option__main">
                        <span class="row" style="gap:8px">
                          <strong class="mono">{{ image.tag }}</strong>
                          @if (image.tag === currentTag()) {
                            <span class="chip chip--red">currently deployed</span>
                          }
                          @if (image.gitCommitSha) {
                            <span class="mono muted">{{ image.gitCommitSha.slice(0, 7) }}</span>
                          }
                        </span>
                        <span class="option__meta">
                          {{ image.author || 'unknown author' }} · {{ image.pushedAt | date: 'dd MMM yyyy, HH:mm' }}
                        </span>
                      </span>
                      <span class="option__digest mono">{{ (image.digest || '').slice(0, 19) }}</span>
                    </label>
                  }
                </div>
              }
            </div>

            <div class="form-grid" style="margin-top:14px">
              <label class="field span-2">
                <span class="field__label">Reason (recorded in the commit message)</span>
                <input class="input" name="reason" [(ngModel)]="reason"
                       placeholder="e.g. 5xx spike after release, reverting to last stable build" />
              </label>
            </div>

            <label class="switch" style="margin-top:12px">
              <input type="checkbox" name="sync" [(ngModel)]="triggerSync" />
              <span>Trigger ArgoCD sync immediately after the values commit</span>
            </label>

            @if (error()) {
              <p class="field__error" style="margin-top:12px">{{ error() }}</p>
            }
          </div>

          <footer class="dialog__foot">
            <span class="muted" style="font-size:11.5px">
              Rolling back rewrites <span class="mono">image.tag</span> in the environment values file.
            </span>
            <div class="row">
              <button class="btn" (click)="close()">Cancel</button>
              <button class="btn btn--primary" [disabled]="!target() || busy()" (click)="submit()">
                {{ busy() ? 'Committing…' : 'Roll back to ' + (target() || '—') }}
              </button>
            </div>
          </footer>
        }
      </section>
    </div>
  `,
  styles: [
    `
      .overlay {
        position: fixed;
        inset: 0;
        background: rgba(18, 19, 23, 0.45);
        backdrop-filter: blur(2px);
        display: flex;
        align-items: center;
        justify-content: center;
        padding: 20px;
        z-index: 90;
      }
      .dialog {
        width: min(660px, 100%);
        max-height: 88vh;
        display: flex;
        flex-direction: column;
        background: #fff;
        border-radius: 12px;
        box-shadow: var(--shadow-lg);
        overflow: hidden;
      }
      .dialog__head {
        display: flex;
        align-items: flex-start;
        justify-content: space-between;
        gap: 12px;
        padding: 16px 18px;
        border-bottom: 1px solid var(--line);
      }
      .dialog__mark {
        width: 28px;
        height: 28px;
        border-radius: 8px;
        background: var(--red-50);
        color: var(--red-600);
        display: inline-flex;
        align-items: center;
        justify-content: center;
        flex: none;
      }
      .dialog__title { font-size: 15px; font-weight: 700; color: var(--ink-900); }
      .dialog__body { padding: 18px; overflow: auto; }
      .dialog__foot {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 14px;
        padding: 13px 18px;
        border-top: 1px solid var(--line);
        background: #fcfcfd;
      }
      .options { display: flex; flex-direction: column; gap: 7px; }
      .option {
        display: flex;
        align-items: center;
        gap: 10px;
        border: 1px solid var(--line);
        border-radius: 8px;
        padding: 9px 12px;
        cursor: pointer;
        transition: border-color 120ms ease, background 120ms ease;
      }
      .option:hover { border-color: var(--red-200); background: #fffafb; }
      .option--selected { border-color: var(--red-500); background: var(--red-50); }
      .option input { accent-color: var(--red-600); }
      .option__main { display: flex; flex-direction: column; gap: 2px; flex: 1; min-width: 0; }
      .option__meta { font-size: 11.5px; color: var(--ink-400); }
      .option__digest { font-size: 10.5px; color: var(--ink-300); }
      .result { display: flex; gap: 12px; align-items: flex-start; background: var(--ok-bg); border: 1px solid #cfeadd; border-radius: 8px; padding: 14px; }
      .result__icon { width: 30px; height: 30px; border-radius: 50%; background: #fff; color: var(--ok); display: inline-flex; align-items: center; justify-content: center; flex: none; }
      .kv { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; margin: 16px 0 0; }
      .kv dt { font-size: 10.5px; letter-spacing: 0.07em; text-transform: uppercase; color: var(--ink-400); }
      .kv dd { margin: 3px 0 0; font-size: 12.5px; color: var(--ink-800); word-break: break-all; }
    `,
  ],
})
export class RollbackDialogComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly toast = inject(ToastService);

  readonly service = input.required<ServiceDashboard>();
  readonly initialTag = input<string | null>(null);
  readonly environment = input.required<string>();
  readonly closed = output<void>();
  readonly rolledBack = output<RollbackResult>();

  readonly result = signal<RollbackResult | null>(null);
  readonly busy = signal(false);
  readonly error = signal<string | null>(null);
  readonly target = signal<string | null>(null);
  readonly images = signal<ContainerImage[]>([]);
  readonly triggerSync = true;
  reason = '';

  readonly currentTag = signal<string | null>(null);
  readonly helmPath = signal('');

  ngOnInit(): void {
    const images = this.service().recentImages.slice(0, 5).filter((img) => !img.currentlyRunning);
    this.images.set(images);
    const preselected = this.initialTag();
    const preferred = images.find((img) => img.tag === preselected);
    this.target.set(preferred?.tag ?? images[0]?.tag ?? null);
    this.currentTag.set(this.service().latestRunningImage?.tag ?? null);
    this.helmPath.set(`helm/values-${this.environment()}.yaml`);
    this.api.helmValues(this.service().serviceName, this.environment()).subscribe({
      next: (inspect) => this.helmPath.set(inspect.resolvedPath),
      error: () => undefined,
    });
  }

  submit(): void {
    const tag = this.target();
    if (!tag) return;
    this.busy.set(true);
    this.error.set(null);
    this.api
      .rollback({
        serviceName: this.service().serviceName,
        environment: this.environment(),
        targetImageTag: tag,
        reason: this.reason,
        triggerArgoSync: this.triggerSync,
      })
      .subscribe({
        next: (res) => {
          this.busy.set(false);
          this.result.set(res);
          this.helmPath.set(res.helmValuesFile);
          this.toast.success(`Rollback committed for ${res.serviceName}`, `Now targeting ${res.rolledBackToTag}`);
          this.rolledBack.emit(res);
        },
        error: (err) => {
          this.busy.set(false);
          this.error.set(err?.error?.detail ?? 'Rollback failed. Check the GitHub token and ArgoCD connectivity.');
        },
      });
  }

  close(): void {
    this.closed.emit();
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.close();
  }
}
