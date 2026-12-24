import { Injectable, inject, signal } from '@angular/core';
import { NotificationApi } from './notification.api';

/** Holds the unread count shown in the customer shell badge. Failures are silent: the badge is best-effort. */
@Injectable({ providedIn: 'root' })
export class NotificationStore {
  private readonly api = inject(NotificationApi);
  readonly unread = signal(0);

  refresh(): void {
    this.api.list().subscribe({
      next: (l) => this.unread.set(l.unreadCount),
      error: () => undefined,
    });
  }

  set(count: number): void {
    this.unread.set(count);
  }
}
