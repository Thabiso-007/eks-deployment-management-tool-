import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ToastService } from '../core/toast.service';
import { IconComponent } from './icon';

@Component({
  selector: 'app-toast-host',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <div class="toast-stack" role="status" aria-live="polite">
      @for (toast of store.toasts(); track toast.id) {
        <article class="toast" [class]="'toast toast--' + toast.tone">
          <span class="toast__icon">
            <app-icon [name]="toast.tone === 'error' ? 'alert' : toast.tone === 'success' ? 'check' : 'cloud'" [size]="14" />
          </span>
          <div class="stack" style="gap:2px;flex:1;min-width:0">
            <strong class="toast__title">{{ toast.title }}</strong>
            @if (toast.detail) {
              <span class="toast__detail">{{ toast.detail }}</span>
            }
          </div>
          <button class="toast__close" (click)="store.dismiss(toast.id)" aria-label="Dismiss">
            <app-icon name="close" [size]="12" />
          </button>
        </article>
      }
    </div>
  `,
  styles: [
    `
      .toast-stack {
        position: fixed;
        right: 20px;
        bottom: 20px;
        display: flex;
        flex-direction: column;
        gap: 9px;
        z-index: 120;
        width: min(380px, calc(100vw - 40px));
      }
      .toast {
        display: flex;
        gap: 10px;
        align-items: flex-start;
        background: #fff;
        border: 1px solid var(--line);
        border-left: 3px solid var(--ink-300);
        border-radius: 9px;
        padding: 11px 12px;
        box-shadow: var(--shadow-md);
        animation: slide-in 160ms ease;
      }
      .toast--success { border-left-color: var(--ok); }
      .toast--error { border-left-color: var(--red-600); }
      .toast--info { border-left-color: var(--ink-700); }
      .toast__icon { color: var(--ok); margin-top: 1px; }
      .toast--error .toast__icon { color: var(--red-600); }
      .toast--info .toast__icon { color: var(--ink-700); }
      .toast__title { font-size: 12.5px; color: var(--ink-900); }
      .toast__detail { font-size: 11.5px; color: var(--ink-500); }
      .toast__close { border: none; background: none; color: var(--ink-300); cursor: pointer; padding: 2px; }
      .toast__close:hover { color: var(--ink-700); }
      @keyframes slide-in { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: none; } }
    `,
  ],
})
export class ToastHostComponent {
  readonly store = inject(ToastService);
}
