import { Pipe, PipeTransform } from '@angular/core';

@Pipe({ name: 'daysUntil' })
export class DaysUntilPipe implements PipeTransform {
  transform(value: string | null | undefined): string {
    if (!value) return '—';
    const target = new Date(value).getTime();
    if (Number.isNaN(target)) return '—';
    const days = Math.ceil((target - Date.now()) / 86_400_000);
    if (days < 0) return `expired ${Math.abs(days)}d ago`;
    if (days === 0) return 'expires today';
    return `expires in ${days}d`;
  }
}
