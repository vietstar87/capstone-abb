import { Component, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { AuthService } from './core/auth/auth.service';
import { badgeLabel, badgeText } from './customer/notifications/notification.models';
import { NotificationStore } from './customer/notifications/notification.store';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  protected readonly auth = inject(AuthService);
  protected readonly notifications = inject(NotificationStore);
  protected readonly badgeLabel = badgeLabel;
  protected readonly badgeText = badgeText;

  constructor() {
    // Keep the unread badge fresh on every navigation for customers (best-effort, errors ignored).
    inject(Router)
      .events.pipe(
        filter((e) => e instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => {
        if (this.auth.isAuthenticated && this.auth.hasRole('CUSTOMER')) this.notifications.refresh();
      });
  }
}
