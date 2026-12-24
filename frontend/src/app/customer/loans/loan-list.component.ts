import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiError, describeError } from '../../core/http/api-error';
import { LoanApi } from './loan.api';
import { Loan, formatVnd, statusLabel } from './loan.models';

@Component({
  selector: 'app-loan-list',
  imports: [RouterLink, DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 id="loans-title">Hồ sơ vay của tôi</h1>
    <p><a routerLink="/customer/loans/new" class="btn" data-testid="loan-new-link">Gửi hồ sơ vay mới</a></p>

    @if (loading()) {
      <p role="status" data-testid="loan-list-loading">Đang tải danh sách hồ sơ…</p>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="loan-list-error">
        <p>{{ e }}</p>
        <button type="button" (click)="load()" data-testid="loan-list-retry">Thử lại</button>
      </div>
    } @else if (loans().length === 0) {
      <p data-testid="loan-list-empty">Bạn chưa có hồ sơ vay nào.</p>
    } @else {
      <table aria-labelledby="loans-title" data-testid="loan-table">
        <thead>
          <tr>
            <th scope="col">Ngày gửi</th>
            <th scope="col">Số tiền</th>
            <th scope="col">Kỳ hạn</th>
            <th scope="col">Trạng thái</th>
            <th scope="col"><span class="sr-only">Chi tiết</span></th>
          </tr>
        </thead>
        <tbody>
          @for (l of loans(); track l.id) {
            <tr [attr.data-testid]="'loan-row-' + l.id">
              <td>{{ l.createdAt | date: 'dd/MM/yyyy HH:mm' }}</td>
              <td>{{ vnd(l.amount) }}</td>
              <td>{{ l.termMonths }} tháng</td>
              <td><span [attr.data-status]="l.status" data-testid="loan-status">{{ label(l.status) }}</span></td>
              <td>
                <a [routerLink]="['/customer/loans', l.id]" [attr.aria-label]="'Xem chi tiết hồ sơ ' + l.id"
                   [attr.data-testid]="'loan-detail-link-' + l.id">Chi tiết</a>
              </td>
            </tr>
          }
        </tbody>
      </table>
    }
  `,
})
export class LoanListComponent implements OnInit {
  private readonly api = inject(LoanApi);
  readonly loans = signal<Loan[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly vnd = formatVnd;
  readonly label = statusLabel;

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.list().subscribe({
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
