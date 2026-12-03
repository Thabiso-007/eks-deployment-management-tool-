import { Injectable, signal } from '@angular/core';

export interface Toast {
  id: number;
  title: string;
  detail?: string;
  tone: 'success' | 'error' | 'info';
}

@Injectable({ providedIn: 'root' })
export class ToastService {
  readonly toasts = signal<Toast[]>([]);
  private counter = 0;

  success(title: string, detail?: string): void {
    this.push({ title, detail, tone: 'success' });
  }

  error(title: string, detail?: string): void {
    this.push({ title, detail, tone: 'error' });
  }

  info(title: string, detail?: string): void {
    this.push({ title, detail, tone: 'info' });
  }

  dismiss(id: number): void {
    this.toasts.update((items) => items.filter((t) => t.id !== id));
  }

  private push(toast: Omit<Toast, 'id'>): void {
    const id = ++this.counter;
    this.toasts.update((items) => [...items, { ...toast, id }]);
    setTimeout(() => this.dismiss(id), 5200);
  }
}
