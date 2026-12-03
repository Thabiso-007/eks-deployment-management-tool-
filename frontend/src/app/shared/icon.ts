import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export type IconName =
  | 'overview'
  | 'services'
  | 'networking'
  | 'repositories'
  | 'delivery'
  | 'environments'
  | 'search'
  | 'chevron'
  | 'refresh'
  | 'alert'
  | 'check'
  | 'close'
  | 'rollback'
  | 'external'
  | 'lock'
  | 'clock'
  | 'plus'
  | 'cloud'
  | 'branch'
  | 'terminal'
  | 'layers'
  | 'server'
  | 'shield'
  | 'tag'
  | 'pull';

@Component({
  selector: 'app-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      [attr.width]="size()"
      [attr.height]="size()"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.7"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
      [class]="'icon icon--' + name()"
    >
      @switch (name()) {
        @case ('overview') {
          <rect x="3" y="3" width="7.5" height="7.5" rx="1.6" />
          <rect x="13.5" y="3" width="7.5" height="7.5" rx="1.6" />
          <rect x="3" y="13.5" width="7.5" height="7.5" rx="1.6" />
          <rect x="13.5" y="13.5" width="7.5" height="7.5" rx="1.6" />
        }
        @case ('services') {
          <path d="M12 2.8 20 7.4v9.2L12 21.2 4 16.6V7.4z" />
          <path d="m4 7.4 8 4.6 8-4.6M12 12v9.2" />
        }
        @case ('networking') {
          <circle cx="12" cy="4.5" r="2.2" />
          <circle cx="5" cy="19" r="2.2" />
          <circle cx="19" cy="19" r="2.2" />
          <path d="M12 6.7v4.8m0 0-5.6 5.3M12 11.5l5.6 5.3" />
        }
        @case ('repositories') {
          <path d="M4 5.2A2.2 2.2 0 0 1 6.2 3h12.3v16.4H6.2A2.2 2.2 0 0 0 4 21.6z" />
          <path d="M4 19.4A2.2 2.2 0 0 1 6.2 17.2h12.3" />
          <path d="M8.4 7.4h6.4" />
        }
        @case ('delivery') {
          <path d="M13.5 3.5c3.6 1 6.4 3.8 7 7.2-3.4-.4-6.2-2.4-8-5.2z" />
          <path d="M4 20c.8-4.6 3-8.4 6.4-10.8" />
          <path d="M4.4 15.6 3 21l5.4-1.4" />
          <circle cx="16.6" cy="7.4" r="1.1" />
        }
        @case ('environments') {
          <rect x="3" y="4" width="18" height="5.4" rx="1.6" />
          <rect x="3" y="14.6" width="18" height="5.4" rx="1.6" />
          <path d="M6.6 6.7h.01M6.6 17.3h.01" />
        }
        @case ('search') {
          <circle cx="10.8" cy="10.8" r="6.6" />
          <path d="m20 20-4.4-4.4" />
        }
        @case ('chevron') {
          <path d="m9 5.5 6.5 6.5L9 18.5" />
        }
        @case ('refresh') {
          <path d="M20 11.5A8 8 0 0 0 6.3 6.4L4 8.6" />
          <path d="M4 4.2v4.4h4.4" />
          <path d="M4 12.5a8 8 0 0 0 13.7 5.1L20 15.4" />
          <path d="M20 19.8v-4.4h-4.4" />
        }
        @case ('alert') {
          <path d="M12 3.6 21 19.6H3z" />
          <path d="M12 9.4v4.2M12 16.6h.01" />
        }
        @case ('check') {
          <path d="m4.5 12.8 4.8 4.7L19.5 6.5" />
        }
        @case ('close') {
          <path d="M6 6l12 12M18 6 6 18" />
        }
        @case ('rollback') {
          <path d="M4 9.5h10.5a4.8 4.8 0 0 1 0 9.6H9" />
          <path d="M8 5.5 4 9.5l4 4" />
        }
        @case ('external') {
          <path d="M14 4h6v6" />
          <path d="M20 4 11 13" />
          <path d="M18 14.5V19a1.6 1.6 0 0 1-1.6 1.6H5A1.6 1.6 0 0 1 3.4 19V7.8A1.6 1.6 0 0 1 5 6.2h4.6" />
        }
        @case ('lock') {
          <rect x="4.6" y="10.4" width="14.8" height="9.8" rx="1.8" />
          <path d="M8.4 10.4V7.6a3.6 3.6 0 0 1 7.2 0v2.8" />
        }
        @case ('clock') {
          <circle cx="12" cy="12" r="8.4" />
          <path d="M12 7.4V12l3.2 2" />
        }
        @case ('plus') {
          <path d="M12 5v14M5 12h14" />
        }
        @case ('cloud') {
          <path d="M7.2 18.6h10a3.8 3.8 0 0 0 .4-7.6A5.6 5.6 0 0 0 6.8 10a4.3 4.3 0 0 0 .4 8.6Z" />
        }
        @case ('branch') {
          <circle cx="6.5" cy="4.8" r="2.1" />
          <circle cx="6.5" cy="19.2" r="2.1" />
          <circle cx="17.5" cy="8.2" r="2.1" />
          <path d="M6.5 6.9v10.2M17.5 10.3c0 3.6-3.5 4.4-7 5.2" />
        }
        @case ('terminal') {
          <rect x="3" y="4" width="18" height="16" rx="2" />
          <path d="m7 9.5 2.8 2.6L7 14.7M12.5 15h4" />
        }
        @case ('layers') {
          <path d="m12 3 8.5 4.6L12 12.2 3.5 7.6z" />
          <path d="m3.5 12.4 8.5 4.6 8.5-4.6M3.5 16.8l8.5 4.6 8.5-4.6" />
        }
        @case ('server') {
          <rect x="3.4" y="4" width="17.2" height="6.4" rx="1.6" />
          <rect x="3.4" y="13.6" width="17.2" height="6.4" rx="1.6" />
          <path d="M7 7.2h.01M7 16.8h.01" />
        }
        @case ('shield') {
          <path d="M12 3.2 19.4 6v6.1c0 4.1-2.9 7.1-7.4 8.7-4.5-1.6-7.4-4.6-7.4-8.7V6z" />
          <path d="m9.2 11.9 2 2 3.6-3.9" />
        }
        @case ('tag') {
          <path d="M4 4h6.8L20 13.2 13.2 20 4 10.8z" />
          <circle cx="8.2" cy="8.2" r="1.3" />
        }
        @case ('pull') {
          <path d="M12 4v11" />
          <path d="m7.6 10.6 4.4 4.4 4.4-4.4" />
          <path d="M4.5 19.6h15" />
        }
      }
    </svg>
  `,
  styles: [':host{display:inline-flex;align-items:center;justify-content:center;}'],
})
export class IconComponent {
  readonly name = input<IconName>('overview');
  readonly size = input<number>(16);
  readonly stroke = computed(() => this.size());
}
