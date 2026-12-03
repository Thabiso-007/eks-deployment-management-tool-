import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ContainerImage } from '../core/models';

/** Five-slot image history strip; empty slots make a missing deployment obvious. */
@Component({
  selector: 'app-image-timeline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="timeline">
      @for (slot of slots(); track slot.index) {
        @if (slot.image) {
          <div
            class="slot"
            [class.slot--running]="slot.image.currentlyRunning"
            [title]="slot.image.fullImageRef + ' · pushed ' + slot.image.pushedAt"
          >
            <span class="slot__tag mono">{{ slot.image.tag }}</span>
            <span class="slot__meta">{{ slot.image.currentlyRunning ? 'running' : 'published' }}</span>
          </div>
        } @else {
          <div class="slot slot--empty" title="No image published in this slot">
            <span class="slot__tag">—</span>
            <span class="slot__meta">empty</span>
          </div>
        }
      }
    </div>
    <div class="timeline__legend">
      <span class="muted">{{ images().length }} of 5 build slots populated</span>
      @if (images().length === 0) {
        <span class="chip chip--danger">no image</span>
      }
    </div>
  `,
  styles: [
    `
      .timeline { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 5px; }
      .slot {
        border: 1px solid var(--line);
        border-radius: 5px;
        padding: 6px 6px 5px;
        background: #fff;
        min-width: 0;
        display: flex;
        flex-direction: column;
        gap: 1px;
      }
      .slot__tag { font-weight: 700; color: var(--ink-700); font-size: 11px; overflow: hidden; text-overflow: ellipsis; }
      .slot__meta { font-size: 9px; letter-spacing: 0.05em; text-transform: uppercase; color: var(--ink-300); }
      .slot--running { border-color: var(--red-300); background: var(--red-50); }
      .slot--running .slot__tag { color: var(--red-700); }
      .slot--running .slot__meta { color: var(--red-500); font-weight: 700; }
      .slot--empty { border-style: dashed; background: #fcfcfd; }
      .slot--empty .slot__tag { color: var(--ink-300); }
      .timeline__legend { display: flex; align-items: center; justify-content: space-between; margin-top: 6px; font-size: 11px; }
    `,
  ],
})
export class ImageTimelineComponent {
  readonly images = input<ContainerImage[]>([]);

  readonly slots = computed(() => {
    const list = this.images().slice(0, 5);
    const result = Array.from({ length: 5 }, (_, index) => ({
      index,
      image: list[index] ?? null,
    }));
    return result as { index: number; image: ContainerImage | null }[];
  });
}
