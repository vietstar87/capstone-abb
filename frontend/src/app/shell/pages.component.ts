import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-forbidden',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Không có quyền truy cập</h1>
    <p role="alert" data-testid="forbidden-message">Tài khoản của bạn không có quyền xem trang này.</p>
    <a routerLink="/" data-testid="forbidden-home-link">Về trang chính</a>
  `,
})
export class ForbiddenComponent {}

@Component({
  selector: 'app-admin-placeholder',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<h1>Khu vực quản trị</h1><p data-testid="admin-placeholder">Chức năng quản trị sẽ được bổ sung.</p>`,
})
export class AdminPlaceholderComponent {}
