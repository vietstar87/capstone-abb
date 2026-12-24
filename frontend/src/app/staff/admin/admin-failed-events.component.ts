import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Announcer } from '../../core/a11y/announcer.service';
import { ConfirmDialogComponent } from '../../core/a11y/confirm-dialog.component';
import { ApiError, describeError } from '../../core/http/api-error';
import { AdminApi } from './admin.api';
import { FailedEvent, replayErrorMessage, replayOutcomeText } from './admin.models';

@Component({
  selector: 'app-admin-failed-events',
  imports: [DatePipe, ConfirmDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 id="fe-title">Event lỗi vĩnh viễn (.DLT)</h2>
    <button type="button" class="secondary" (click)="load()" [disabled]="loading()" data-testid="fe-refresh">Làm mới</button>
    @if (outcome(); as o) {
      <p [attr.role]="o.ok ? 'status' : 'alert'" [class.error]="!o.ok" [class.notice]="o.ok" data-testid="fe-outcome">{{ o.text }}</p>
    }
    @if (loading()) {
      <p role="status" data-testid="fe-loading">Đang tải event lỗi…</p>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="fe-error">
        <p>{{ e }}</p><button type="button" (click)="load()" data-testid="fe-retry">Thử lại</button>
      </div>
    } @else if (events().length === 0) {
      <p data-testid="fe-empty">Không có event lỗi nào.</p>
    } @else {
      <table aria-labelledby="fe-title" data-testid="fe-table">
        <thead><tr>
          <th scope="col">#</th><th scope="col">Topic</th><th scope="col">Hồ sơ</th><th scope="col">Nhóm consumer</th>
          <th scope="col">Lỗi</th><th scope="col">Thời điểm</th><th scope="col"><span class="sr-only">Thao tác</span></th>
        </tr></thead>
        <tbody>
          @for (ev of events(); track ev.id) {
            <tr [attr.data-testid]="'fe-row-' + ev.id">
              <td>{{ ev.id }}</td>
              <td class="mono">{{ ev.topic }}</td>
              <td class="mono">{{ ev.loanId ? ev.loanId.slice(0, 8) : '—' }}</td>
              <td>{{ ev.consumerGroup }}</td>
              <td>{{ ev.exception }}</td>
              <td>{{ ev.seenAt | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
              <td>
                <button type="button" (click)="selected.set(ev)" [disabled]="busyId() === ev.id"
                        [attr.aria-label]="'Phát lại event ' + ev.id" [attr.data-testid]="'fe-replay-' + ev.id">Phát lại</button>
                @if (rowError()[ev.id]; as re) {
                  <p role="alert" class="error" [attr.data-testid]="'fe-row-error-' + ev.id">{{ re }}</p>
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    }
    @if (selected(); as s) {
      <app-confirm-dialog title="Phát lại event lỗi?" [message]="'Phát lại event #' + s.id + ' (' + s.topic + ') theo tác động của nó.'"
                          confirmLabel="Phát lại" [busy]="busyId() === s.id" testId="fe-confirm-dialog"
                          (confirmed)="replay(s)" (dismissed)="selected.set(null)" />
    }
  `,
})
export class AdminFailedEventsComponent implements OnInit {
  private readonly api = inject(AdminApi);
  private readonly announcer = inject(Announcer);
  readonly events = signal<FailedEvent[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly selected = signal<FailedEvent | null>(null);
  readonly busyId = signal<number | null>(null);
  readonly outcome = signal<{ ok: boolean; text: string } | null>(null);
  readonly rowError = signal<Record<number, string>>({});

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.failedEvents().subscribe({
      next: (l) => {
        this.events.set(l);
        this.loading.set(false);
      },
      error: (e: ApiError) => {
        this.error.set(describeError(e));
        this.loading.set(false);
      },
    });
  }

  replay(ev: FailedEvent): void {
    this.busyId.set(ev.id);
    this.outcome.set(null);
    this.rowError.update((m) => ({ ...m, [ev.id]: '' }));
    this.api.replay(ev.id).subscribe({
      next: (r) => {
        const o = replayOutcomeText(r);
        this.busyId.set(null);
        this.selected.set(null);
        this.outcome.set(o);
        this.announcer.announce(o.text, o.ok ? 'polite' : 'assertive');
      },
      error: (e: ApiError) => {
        const text = replayErrorMessage(e);
        this.busyId.set(null);
        this.selected.set(null);
        this.rowError.update((m) => ({ ...m, [ev.id]: text }));
        this.announcer.announce(text, 'assertive');
      },
    });
  }
}
