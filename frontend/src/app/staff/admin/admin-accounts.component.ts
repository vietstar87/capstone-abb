import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { Announcer } from '../../core/a11y/announcer.service';
import { ConfirmDialogComponent } from '../../core/a11y/confirm-dialog.component';
import { ApiError } from '../../core/http/api-error';
import { AdminApi } from './admin.api';
import { ADMIN_ROLES, Account, AdminRole, UUID_RE, accountErrorMessage, upsertAccount } from './admin.models';

interface Pending {
  kind: 'disable' | 'revoke';
  account: Account;
  role?: AdminRole;
}

@Component({
  selector: 'app-admin-accounts',
  imports: [FormsModule, ConfirmDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2>Tạo tài khoản</h2>
    <form (ngSubmit)="create()" class="create-form" data-testid="account-create-form">
      <div class="field"><label for="acc-username">Tên đăng nhập (tối thiểu 3 ký tự)</label>
        <input id="acc-username" name="username" [ngModel]="username()" (ngModelChange)="username.set($event)" required minlength="3" data-testid="account-username-input" /></div>
      <div class="field"><label for="acc-email">Email</label>
        <input id="acc-email" name="email" type="email" [ngModel]="email()" (ngModelChange)="email.set($event)" required data-testid="account-email-input" /></div>
      <div class="field"><label for="acc-fullname">Họ và tên</label>
        <input id="acc-fullname" name="fullName" [ngModel]="fullName()" (ngModelChange)="fullName.set($event)" required data-testid="account-fullname-input" /></div>
      <div class="field"><label for="acc-password">Mật khẩu</label>
        <input id="acc-password" name="password" type="password" autocomplete="new-password" [ngModel]="password()" (ngModelChange)="password.set($event)" required data-testid="account-password-input" /></div>
      <div class="field"><label for="acc-role">Vai trò</label>
        <select id="acc-role" name="role" [ngModel]="role()" (ngModelChange)="role.set($event)" data-testid="account-role-select">
          @for (r of roles; track r) { <option [value]="r">{{ r }}</option> }
        </select></div>
      <label><input type="checkbox" name="temporary" [ngModel]="temporary()" (ngModelChange)="temporary.set($event)" data-testid="account-temporary-checkbox" /> Mật khẩu tạm (bắt đổi lần đầu đăng nhập)</label>
      <p><button type="submit" [disabled]="busy() || !canCreate()" data-testid="account-create-button">Tạo tài khoản</button></p>
    </form>

    @if (error(); as e) {
      <p role="alert" class="error" data-testid="account-error">{{ e }}</p>
    }
    @if (notice(); as n) {
      <p role="status" class="notice" data-testid="account-notice">{{ n }}</p>
    }

    <h2>Cấp / thu hồi / vô hiệu hoá theo mã tài khoản</h2>
    <p class="muted">Dịch vụ không có API liệt kê tài khoản; nhập mã (subject) của tài khoản cần thao tác.</p>
    <div class="inline-form">
      <div class="field"><label for="acc-subject">Mã tài khoản (subject, UUID)</label>
        <input id="acc-subject" [ngModel]="subject()" (ngModelChange)="subject.set($event.trim())"
               [attr.aria-invalid]="subject() !== '' && !subjectValid()" data-testid="account-subject-input" /></div>
      <div class="field"><label for="acc-grant-role">Vai trò</label>
        <select id="acc-grant-role" [ngModel]="targetRole()" (ngModelChange)="targetRole.set($event)" data-testid="account-target-role-select">
          @for (r of roles; track r) { <option [value]="r">{{ r }}</option> }
        </select></div>
      <div class="field">
        <button type="button" (click)="grant()" [disabled]="busy() || !subjectValid()" data-testid="account-grant-button">Cấp quyền</button>
      </div>
      <div class="field">
        <button type="button" class="secondary" (click)="askRevokeBySubject()" [disabled]="busy() || !subjectValid()" data-testid="account-revoke-button">Thu hồi quyền</button>
      </div>
      <div class="field">
        <button type="button" class="danger" (click)="askDisableBySubject()" [disabled]="busy() || !subjectValid()" data-testid="account-disable-button">Vô hiệu hoá</button>
      </div>
    </div>
    @if (subject() !== '' && !subjectValid()) {
      <small class="error" data-testid="account-subject-error">Mã tài khoản phải là UUID hợp lệ.</small>
    }

    <h2 id="touched-title">Tài khoản đã thao tác trong phiên này</h2>
    @if (accounts().length === 0) {
      <p data-testid="accounts-empty">Chưa có tài khoản nào được tạo hoặc thao tác trong phiên này.</p>
    } @else {
      <table aria-labelledby="touched-title" data-testid="accounts-table">
        <thead><tr>
          <th scope="col">Tên đăng nhập</th><th scope="col">Mã (subject)</th><th scope="col">Trạng thái</th>
          <th scope="col">Vai trò</th><th scope="col"><span class="sr-only">Thao tác</span></th>
        </tr></thead>
        <tbody>
          @for (a of accounts(); track a.subject) {
            <tr [attr.data-testid]="'account-row-' + a.subject">
              <td>{{ a.username }}</td>
              <td class="mono">{{ a.subject }}</td>
              <td>{{ a.enabled ? 'Đang hoạt động' : 'Đã vô hiệu hoá' }}</td>
              <td data-testid="account-roles">{{ a.roles.join(', ') || '—' }}</td>
              <td>
                @for (r of a.roles; track r) {
                  <button type="button" class="secondary" (click)="askRevoke(a, r)" [disabled]="busy()"
                          [attr.aria-label]="'Thu hồi ' + r + ' của ' + a.username" [attr.data-testid]="'account-revoke-' + a.subject + '-' + r">Thu hồi {{ r }}</button>
                }
                @if (a.enabled) {
                  <button type="button" class="danger" (click)="askDisable(a)" [disabled]="busy()"
                          [attr.aria-label]="'Vô hiệu hoá ' + a.username" [attr.data-testid]="'account-disable-' + a.subject">Vô hiệu hoá</button>
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    }

    @if (pending(); as p) {
      <app-confirm-dialog
        [title]="p.kind === 'disable' ? 'Vô hiệu hoá tài khoản?' : 'Thu hồi quyền?'"
        [message]="p.kind === 'disable' ? 'Vô hiệu hoá tài khoản ' + p.account.username + ' có hiệu lực ngay.' : 'Thu hồi vai trò ' + p.role + ' của ' + p.account.username + '.'"
        [confirmLabel]="p.kind === 'disable' ? 'Vô hiệu hoá' : 'Thu hồi'" [busy]="busy()" testId="account-confirm-dialog"
        (confirmed)="runPending(p)" (dismissed)="pending.set(null)" />
    }
  `,
})
export class AdminAccountsComponent {
  private readonly api = inject(AdminApi);
  private readonly announcer = inject(Announcer);
  readonly roles = ADMIN_ROLES;

  readonly username = signal('');
  readonly email = signal('');
  readonly fullName = signal('');
  readonly password = signal('');
  readonly role = signal<AdminRole>('OFFICER');
  readonly temporary = signal(false);
  readonly subject = signal('');
  readonly targetRole = signal<AdminRole>('OFFICER');

  readonly accounts = signal<Account[]>([]);
  readonly busy = signal(false);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);
  readonly pending = signal<Pending | null>(null);

  subjectValid(): boolean {
    return UUID_RE.test(this.subject());
  }

  canCreate(): boolean {
    return this.username().length >= 3 && !!this.email() && !!this.fullName() && !!this.password();
  }

  create(): void {
    if (!this.canCreate()) return;
    this.run(
      this.api.createAccount({
        username: this.username(),
        email: this.email(),
        fullName: this.fullName(),
        password: this.password(),
        temporary: this.temporary(),
        role: this.role(),
      }),
      'Đã tạo tài khoản.',
      () => this.password.set(''),
    );
  }

  grant(): void {
    this.run(this.api.grant(this.subject(), this.targetRole()), 'Đã cấp quyền.');
  }

  askRevokeBySubject(): void {
    if (this.subjectValid()) this.pending.set({ kind: 'revoke', role: this.targetRole(), account: this.stub() });
  }

  askDisableBySubject(): void {
    if (this.subjectValid()) this.pending.set({ kind: 'disable', account: this.stub() });
  }

  askRevoke(a: Account, role: AdminRole): void {
    this.pending.set({ kind: 'revoke', account: a, role });
  }

  askDisable(a: Account): void {
    this.pending.set({ kind: 'disable', account: a });
  }

  runPending(p: Pending): void {
    const obs =
      p.kind === 'disable' ? this.api.disable(p.account.subject) : this.api.revoke(p.account.subject, p.role!);
    this.run(obs, p.kind === 'disable' ? 'Đã vô hiệu hoá tài khoản.' : 'Đã thu hồi quyền.');
  }

  private stub(): Account {
    const s = this.subject();
    return this.accounts().find((a) => a.subject === s) ?? { subject: s, username: s, enabled: true, roles: [] };
  }

  private run(obs: Observable<Account>, okText: string, after?: () => void): void {
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    obs.subscribe({
      next: (a) => {
        this.accounts.update((l) => upsertAccount(l, a));
        this.busy.set(false);
        this.pending.set(null);
        this.notice.set(okText);
        this.announcer.announce(okText);
        after?.();
      },
      error: (e: ApiError) => {
        const text = accountErrorMessage(e);
        this.busy.set(false);
        this.pending.set(null);
        this.error.set(text);
        this.announcer.announce(text, 'assertive');
      },
    });
  }
}
