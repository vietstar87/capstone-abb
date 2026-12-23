import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Announcer } from '../../core/a11y/announcer.service';
import { ApiError, describeError } from '../../core/http/api-error';
import { ConfirmDialogComponent } from '../../core/a11y/confirm-dialog.component';
import { LoanApi } from './loan.api';
import { Loan, canCancelLoan, formatVnd, statusLabel } from './loan.models';

@Component({
  selector: 'app-loan-detail',
  imports: [RouterLink, DatePipe, ConfirmDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p><a routerLink="/customer/loans" data-testid="loan-back-link">← Danh sách hồ sơ</a></p>
    @if (loading()) {
      <p role="status" data-testid="loan-detail-loading">Đang tải hồ sơ…</p>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="loan-detail-error">
        <p>{{ e }}</p>
        <button type="button" (click)="load()" data-testid="loan-detail-retry">Thử lại</button>
      </div>
    } @else if (loan(); as l) {
      <h1>Hồ sơ vay</h1>
      <p class="muted" data-testid="loan-id">Mã hồ sơ: {{ l.id }}</p>
      <p>Trạng thái: <strong [attr.data-status]="l.status" data-testid="loan-status">{{ label(l.status) }}</strong></p>
      @if (actionError(); as ae) {
        <p role="alert" class="error" data-testid="loan-action-error">{{ ae }}</p>
      }
      <dl>
        <dt>Số tiền vay</dt><dd data-testid="loan-amount">{{ vnd(l.amount) }}</dd>
        <dt>Kỳ hạn</dt><dd data-testid="loan-term">{{ l.termMonths }} tháng</dd>
        <dt>Mục đích vay</dt><dd data-testid="loan-purpose">{{ l.purpose }}</dd>
        <dt>Thu nhập hàng tháng khai báo</dt><dd>{{ vnd(l.declaredMonthlyIncome) }}</dd>
        <dt>Ngày gửi</dt><dd>{{ l.createdAt | date: 'dd/MM/yyyy HH:mm' }}</dd>
      </dl>
      @if (l.history?.length) {
        <h2>Lịch sử trạng thái</h2>
        <ol data-testid="loan-history">
          @for (h of l.history; track $index) {
            <li>{{ h.occurredAt | date: 'dd/MM/yyyy HH:mm:ss' }} — {{ label(h.toStatus) }}</li>
          }
        </ol>
      }
      @if (canCancel(l)) {
        <button type="button" class="danger" (click)="confirming.set(true)" [disabled]="busy()" data-testid="loan-cancel-button">
          Huỷ hồ sơ
        </button>
      }
      @if (l.status === 'APPROVED') {
        <p><a [routerLink]="['/customer/loans', l.id, 'disbursement']" data-testid="loan-disbursement-link">Xem kết quả giải ngân</a></p>
      }
      @if (confirming()) {
        <app-confirm-dialog [danger]="true" title="Huỷ hồ sơ vay?" message="Bạn có chắc muốn huỷ hồ sơ này? Thao tác không thể hoàn tác."
                            confirmLabel="Huỷ hồ sơ" testId="loan-cancel-dialog" [busy]="busy()"
                            (confirmed)="cancel(l)" (dismissed)="confirming.set(false)" />
      }
    }
  `,
})
export class LoanDetailComponent implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(LoanApi);
  private readonly announcer = inject(Announcer);
  readonly loan = signal<Loan | null>(null);
  readonly loading = signal(true);
  readonly busy = signal(false);
  readonly confirming = signal(false);
  readonly error = signal<string | null>(null);
  readonly actionError = signal<string | null>(null);
  readonly vnd = formatVnd;
  readonly label = statusLabel;

  ngOnInit(): void {
    this.load();
  }

  canCancel(l: Loan): boolean {
    return canCancelLoan(l.status);
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.get(this.id()).subscribe({
      next: (l) => {
        this.loan.set(l);
        this.loading.set(false);
      },
      error: (e: ApiError) => {
        this.error.set(e.status === 404 ? 'Không tìm thấy hồ sơ.' : describeError(e));
        this.loading.set(false);
      },
    });
  }

  cancel(l: Loan): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.api.cancel(l.id).subscribe({
      next: (updated) => {
        this.loan.set(updated);
        this.busy.set(false);
        this.confirming.set(false);
        this.announcer.announce('Đã huỷ hồ sơ.');
      },
      error: (e: ApiError) => {
        this.actionError.set(describeError(e));
        this.busy.set(false);
        this.confirming.set(false);
        this.announcer.announce(describeError(e), 'assertive');
        if (e.status === 409) this.load();
      },
    });
  }
}
