import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ApiError, describeError } from '../../core/http/api-error';
import { formatVnd, statusLabel } from '../../customer/loans/loan.models';
import { AdminApi } from './admin.api';
import { LoanOverview, bandText } from './admin.models';

@Component({
  selector: 'app-admin-loans',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 id="aloans-title">Tất cả hồ sơ vay</h2>
    <button type="button" class="secondary" (click)="load()" [disabled]="loading()" data-testid="aloans-refresh">Làm mới</button>
    @if (loading()) {
      <p role="status" data-testid="aloans-loading">Đang tải hồ sơ…</p>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="aloans-error">
        <p>{{ e }}</p><button type="button" (click)="load()" data-testid="aloans-retry">Thử lại</button>
      </div>
    } @else if (loans().length === 0) {
      <p data-testid="aloans-empty">Chưa có hồ sơ nào trong hệ thống.</p>
    } @else {
      <table aria-labelledby="aloans-title" data-testid="aloans-table">
        <thead><tr>
          <th scope="col">Hồ sơ</th><th scope="col">Khách hàng</th><th scope="col">Số tiền</th><th scope="col">Kỳ hạn</th>
          <th scope="col">Trạng thái</th><th scope="col">Điểm</th><th scope="col">Khung điểm</th><th scope="col">Cập nhật</th>
        </tr></thead>
        <tbody>
          @for (l of loans(); track l.loanId) {
            <tr [attr.data-testid]="'aloan-row-' + l.loanId">
              <td class="mono">{{ l.loanId.slice(0, 8) }}</td>
              <td class="mono">{{ l.customerId.slice(0, 8) }}</td>
              <td>{{ vnd(l.amount) }}</td>
              <td>{{ l.termMonths }} tháng</td>
              <td data-testid="aloan-status"><span [attr.data-status]="l.status">{{ status(l) }}</span></td>
              <td data-testid="aloan-score">{{ l.score ?? '—' }}</td>
              <td data-testid="aloan-band">{{ band(l) }}</td>
              <td>{{ l.updatedAt | date: 'dd/MM/yyyy HH:mm' }}</td>
            </tr>
          }
        </tbody>
      </table>
    }
  `,
})
export class AdminLoansComponent implements OnInit {
  private readonly api = inject(AdminApi);
  readonly loans = signal<LoanOverview[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly vnd = formatVnd;

  status(l: LoanOverview): string {
    return statusLabel(l.status as never);
  }

  band(l: LoanOverview): string {
    return bandText(l.band);
  }

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.loans().subscribe({
      next: (l) => {
        this.loans.set(l);
        this.loading.set(false);
      },
      error: (e: ApiError) => {
        this.error.set(describeError(e));
        this.loading.set(false);
      },
    });
  }
}
