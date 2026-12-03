import { Pipe, PipeTransform } from '@angular/core';

@Pipe({ name: 'timeAgo' })
export class TimeAgoPipe implements PipeTransform {
  transform(value: string | null | undefined): string {
    if (!value) return '—';
    const timestamp = new Date(value).getTime();
    if (Number.isNaN(timestamp)) return '—';
    const diffSeconds = Math.round((Date.now() - timestamp) / 1000);

    if (diffSeconds < 60) return 'just now';
    const minutes = Math.round(diffSeconds / 60);
    if (minutes < 60) return `${minutes}m ago`;
    const hours = Math.round(minutes / 60);
    if (hours < 24) return `${hours}h ago`;
    const days = Math.round(hours / 24);
    if (days < 30) return `${days}d ago`;
    const months = Math.round(days / 30);
    if (months < 12) return `${months}mo ago`;
    return `${Math.round(months / 12)}y ago`;
  }
}
