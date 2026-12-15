import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Announcer } from '../../core/a11y/announcer.service';
import { ApiError, describeError } from '../../core/http/api-error';
import { formatVnd } from '../../customer/loans/loan.models';
import { ApprovalApi } from './approval.api';
import { BAND_LABELS, DecisionRequest, QueueEntry } from './approval.models';
import { DecisionDialogComponent } from './decision-dialog.component';

@Component({
  selector: 'app-approval-queue',
  imports: [DatePipe, DecisionDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 id="queue-title">Hàng chờ duyệt hồ sơ</h1>
    <button type="button" class="secondary" (click)="load()" [disabled]="loading()" data-testid="queue-refresh-button">Làm mới</button>

    @if (notice(); as n) {
      <p role="status" class="notice" data-testid="queue-notice">{{ n }}</p>
    }

    @if (loading()) {
      <p role="status" data-testid="queue-loading">Đang tải hàng chờ…</p>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="queue-error">
        <p>{{ e }}</p>
        <button type="button" (click)="load()" data-testid="queue-retry">Thử lại</button>
      </div>
    } @else if (entries().length === 0) {
      <p data-testid="queue-empty">Hiện không có hồ sơ nào chờ duyệt.</p>
    } @else {
      <table aria-labelledby="queue-title" data-testid="queue-table">
        <thead>
          <tr>
            <th scope="col">Hồ sơ</th>
            <th scope="col">Số tiền</th>
            <th scope="col">Kỳ hạn</th>
            <th scope="col">Thu nhập</th>
            <th scope="col">Mục đích</th>
            <th scope="col">Điểm</th>
            <th scope="col">Khung điểm</th>
            <th scope="col">Vào hàng chờ</th>
            <th scope="col"><span class="sr-only">Thao tác</span></th>
          </tr>
        </thead>
        <tbody>
          @for (e of entries(); track e.loanId) {
            <tr [attr.data-testid]="'queue-row-' + e.loanId">
              <td class="mono">{{ e.loanId.slice(0, 8) }}</td>
              <td>{{ vnd(e.amount) }}</td>
              <td>{{ e.termMonths }} tháng</td>
              <td>{{ vnd(e.declaredMonthlyIncome) }}</td>
              <td>{{ e.purpose }}</td>
              <td data-testid="queue-score">{{ e.score }}</td>
              <td data-testid="queue-band">{{ bandLabel(e) }}</td>
              <td>{{ e.queuedAt | date: 'dd/MM/yyyy HH:mm' }}</td>
              <td>
                <button type="button" (click)="open(e)" [attr.aria-label]="'Quyết định hồ sơ ' + e.loanId"
                        [attr.data-testid]="'queue-decide-' + e.loanId">Quyết định</button>
              </td>
            </tr>
          }
        </tbody>
      </table>
    }

    @if (selected(); as s) {
      <app-decision-dialog [entry]="s" [busy]="busy()" [error]="dialogError()"
                           (submitted)="decide(s, $event)" (cancelled)="close()" />
    }
  `,
})
export class ApprovalQueueComponent implements OnInit {
  private readonly api = inject(ApprovalApi);
  private readonly announcer = inject(Announcer);

  readonly entries = signal<QueueEntry[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);
  readonly selected = signal<QueueEntry | null>(null);
  readonly busy = signal(false);
  readonly dialogError = signal<string | null>(null);
  readonly vnd = formatVnd;

  bandLabel(e: QueueEntry): string {
    return BAND_LABELS[e.band] ?? e.band;
  }

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.queue().subscribe({
      next: (q) => {
        this.entries.set(q);
        this.loading.set(false);
      },
      error: (e: ApiError) => {
        this.error.set(
          e.status === 503
            ? 'Không lấy được trạng thái hồ sơ từ dịch vụ Loan. Dữ liệu hàng chờ vẫn được giữ, vui lòng thử lại sau.'
            : describeError(e),
        );
        this.loading.set(false);
      },
    });
  }

  open(e: QueueEntry): void {
    this.dialogError.set(null);
    this.selected.set(e);
  }

  close(): void {
    this.selected.set(null);
    this.dialogError.set(null);
  }

  decide(entry: QueueEntry, req: DecisionRequest): void {
    this.busy.set(true);
    this.dialogError.set(null);
    this.api.decide(entry.loanId, req).subscribe({
      next: () => {
        this.busy.set(false);
        this.entries.update((l) => l.filter((x) => x.loanId !== entry.loanId));
        this.close();
        this.setNotice(req.outcome === 'APPROVED' ? 'Đã duyệt hồ sơ.' : 'Đã từ chối hồ sơ.');
      },
      error: (e: ApiError) => {
        this.busy.set(false);
        const text = describeError(e) + (e.traceId ? ` (mã vết: ${e.traceId})` : '');
        this.announcer.announce(text, 'assertive');
        if (e.status === 409) {
          // Someone else decided, or the loan left WAITING_APPROVAL: it is no longer actionable here.
          this.entries.update((l) => l.filter((x) => x.loanId !== entry.loanId));
          this.close();
          this.setNotice(text);
        } else {
          // 403 (role/self) and 503 (dependency down) keep the dialog open to show the reason / allow retry.
          this.dialogError.set(text);
        }
      },
    });
  }

  private setNotice(text: string): void {
    this.notice.set(text);
    this.announcer.announce(text);
  }
}
