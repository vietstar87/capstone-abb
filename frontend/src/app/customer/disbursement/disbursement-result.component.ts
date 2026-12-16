import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiError, describeError } from '../../core/http/api-error';
import { formatVnd } from '../loans/loan.models';
import { DisbursementApi } from './disbursement.api';
import { Disbursement, disbursementLabel } from './disbursement.models';

@Component({
  selector: 'app-disbursement-result',
  imports: [RouterLink, DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p><a [routerLink]="['/customer/loans', id()]" data-testid="disb-back-link">← Chi tiết hồ sơ</a></p>
    <h1>Kết quả giải ngân</h1>
    @if (loading()) {
      <p role="status" data-testid="disb-loading">Đang tải kết quả giải ngân…</p>
    } @else if (notFound()) {
      <p data-testid="disb-empty">Hồ sơ này chưa có kết quả giải ngân. Giải ngân chỉ bắt đầu sau khi hồ sơ được duyệt.</p>
      <button type="button" class="secondary" (click)="load()" data-testid="disb-refresh">Làm mới</button>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="disb-error">
        <p>{{ e }}</p>
        <button type="button" (click)="load()" data-testid="disb-retry">Thử lại</button>
      </div>
    } @else if (d(); as x) {
      <p>Trạng thái: <strong [attr.data-status]="x.status" data-testid="disb-status">{{ label(x.status) }}</strong></p>
      @if (x.simulated) {
        <p class="muted" data-testid="disb-simulated">Giao dịch giải ngân này là MÔ PHỎNG, không có tiền thật được chuyển.</p>
      }
      @if (x.status === 'FAILED' || x.status === 'COMPENSATED') {
        <p role="alert" class="error" data-testid="disb-failure">
          @if (x.status === 'COMPENSATED') { Giải ngân đã được hoàn tác. } @else { Giải ngân không thành công. }
          @if (x.failureReason) { Lý do: {{ x.failureReason }} }
        </p>
      }
      <dl>
        <dt>Số tiền</dt><dd data-testid="disb-amount">{{ vnd(x.amount) }}</dd>
        @if (x.updatedAt) {
          <dt>Cập nhật lúc</dt><dd>{{ x.updatedAt | date: 'dd/MM/yyyy HH:mm:ss' }}</dd>
        }
      </dl>
      @if (x.status === 'PROCESSING') {
        <button type="button" class="secondary" (click)="load()" data-testid="disb-refresh">Làm mới</button>
      }
    }
  `,
})
export class DisbursementResultComponent implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(DisbursementApi);
  readonly d = signal<Disbursement | null>(null);
  readonly loading = signal(true);
  readonly notFound = signal(false);
  readonly error = signal<string | null>(null);
  readonly vnd = formatVnd;
  readonly label = disbursementLabel;

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.notFound.set(false);
    this.api.forLoan(this.id()).subscribe({
      next: (x) => {
        this.d.set(x);
        this.loading.set(false);
      },
      error: (e: ApiError) => {
        if (e.status === 404) this.notFound.set(true);
        else this.error.set(describeError(e));
        this.loading.set(false);
      },
    });
  }
}
