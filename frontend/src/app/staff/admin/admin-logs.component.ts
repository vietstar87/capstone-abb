import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ApiError, describeError } from '../../core/http/api-error';
import { AdminApi } from './admin.api';
import { PermissionLogEntry, ReplayLogEntry } from './admin.models';

@Component({
  selector: 'app-admin-logs',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 id="plog-title">Nhật ký đổi quyền</h2>
    @if (permLoading()) {
      <p role="status" data-testid="plog-loading">Đang tải nhật ký đổi quyền…</p>
    } @else if (permError(); as e) {
      <div role="alert" class="error" data-testid="plog-error"><p>{{ e }}</p><button type="button" (click)="loadPerm()" data-testid="plog-retry">Thử lại</button></div>
    } @else if (perm().length === 0) {
      <p data-testid="plog-empty">Chưa có thao tác đổi quyền nào.</p>
    } @else {
      <table aria-labelledby="plog-title" data-testid="plog-table">
        <thead><tr><th scope="col">Thời điểm</th><th scope="col">Người thực hiện</th><th scope="col">Tài khoản</th><th scope="col">Thao tác</th><th scope="col">Vai trò</th><th scope="col">Kết quả</th><th scope="col">Lý do</th></tr></thead>
        <tbody>
          @for (p of perm(); track p.id) {
            <tr [attr.data-testid]="'plog-row-' + p.id">
              <td>{{ p.at | date: 'dd/MM/yyyy HH:mm:ss' }}</td><td class="mono">{{ p.actor }}</td><td class="mono">{{ p.targetSubject }}</td>
              <td>{{ p.action }}</td><td>{{ p.role ?? '—' }}</td><td>{{ p.result }}</td><td>{{ p.reason ?? '—' }}</td>
            </tr>
          }
        </tbody>
      </table>
    }

    <h2 id="rlog-title">Nhật ký phát lại event</h2>
    @if (replayLoading()) {
      <p role="status" data-testid="rlog-loading">Đang tải nhật ký phát lại…</p>
    } @else if (replayError(); as e) {
      <div role="alert" class="error" data-testid="rlog-error"><p>{{ e }}</p><button type="button" (click)="loadReplay()" data-testid="rlog-retry">Thử lại</button></div>
    } @else if (replay().length === 0) {
      <p data-testid="rlog-empty">Chưa có lần phát lại nào.</p>
    } @else {
      <table aria-labelledby="rlog-title" data-testid="rlog-table">
        <thead><tr><th scope="col">Thời điểm</th><th scope="col">Người thực hiện</th><th scope="col">Event lỗi</th><th scope="col">Hồ sơ</th><th scope="col">Kết quả</th><th scope="col">Lý do</th></tr></thead>
        <tbody>
          @for (r of replay(); track r.id) {
            <tr [attr.data-testid]="'rlog-row-' + r.id">
              <td>{{ r.at | date: 'dd/MM/yyyy HH:mm:ss' }}</td><td class="mono">{{ r.actor }}</td><td>#{{ r.failedEventId }}</td>
              <td class="mono">{{ r.loanId ? r.loanId.slice(0, 8) : '—' }}</td><td>{{ r.result === 'REPLAYED' ? 'Đã phát lại' : 'Bị từ chối' }}</td><td>{{ r.reason ?? '—' }}</td>
            </tr>
          }
        </tbody>
      </table>
    }
  `,
})
export class AdminLogsComponent implements OnInit {
  private readonly api = inject(AdminApi);
  readonly perm = signal<PermissionLogEntry[]>([]);
  readonly permLoading = signal(true);
  readonly permError = signal<string | null>(null);
  readonly replay = signal<ReplayLogEntry[]>([]);
  readonly replayLoading = signal(true);
  readonly replayError = signal<string | null>(null);

  ngOnInit(): void {
    this.loadPerm();
    this.loadReplay();
  }

  loadPerm(): void {
    this.permLoading.set(true);
    this.permError.set(null);
    this.api.permissionLog().subscribe({
      next: (l) => {
        this.perm.set(l);
        this.permLoading.set(false);
      },
      error: (e: ApiError) => {
        this.permError.set(describeError(e));
        this.permLoading.set(false);
      },
    });
  }

  loadReplay(): void {
    this.replayLoading.set(true);
    this.replayError.set(null);
    this.api.replayLog().subscribe({
      next: (l) => {
        this.replay.set(l);
        this.replayLoading.set(false);
      },
      error: (e: ApiError) => {
        this.replayError.set(describeError(e));
        this.replayLoading.set(false);
      },
    });
  }
}
