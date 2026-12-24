import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-admin-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Khu vực quản trị</h1>
    <nav class="tabs" aria-label="Quản trị">
      <a routerLink="accounts" routerLinkActive="active" ariaCurrentWhenActive="page" data-testid="admin-tab-accounts">Tài khoản và quyền</a>
      <a routerLink="loans" routerLinkActive="active" ariaCurrentWhenActive="page" data-testid="admin-tab-loans">Tất cả hồ sơ</a>
      <a routerLink="failed-events" routerLinkActive="active" ariaCurrentWhenActive="page" data-testid="admin-tab-failed">Event lỗi</a>
      <a routerLink="logs" routerLinkActive="active" ariaCurrentWhenActive="page" data-testid="admin-tab-logs">Nhật ký</a>
    </nav>
    <router-outlet />
  `,
})
export class AdminShellComponent {}
