import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export type PillTone = 'ok' | 'warn' | 'danger' | 'neutral' | 'red';

@Component({
  selector: 'app-status-pill',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="chip" [class]="'chip ' + chipClass()">
      <span class="dot"></span>
      {{ label() }}
    </span>
  `,
})
export class StatusPillComponent {
  readonly label = input.required<string>();
  readonly tone = input<string>('neutral');

  readonly chipClass = computed(() => {
    const value = (this.label() || '').toLowerCase();
    if (this.tone() === 'red') return 'chip--red';
    if (this.tone() === 'ok') return 'chip--ok';
    if (this.tone() === 'warn') return 'chip--warn';
    if (this.tone() === 'danger') return 'chip--danger';
    if (value.includes('synced') || value.includes('healthy') || value.includes('issued') || value.includes('success')) {
      return 'chip--ok';
    }
    if (value.includes('outofsync') || value.includes('progress') || value.includes('pending')) return 'chip--warn';
    if (value.includes('degraded') || value.includes('fail') || value.includes('expired') || value.includes('missing')) {
      return 'chip--danger';
    }
    return 'chip--outline';
  });
}
