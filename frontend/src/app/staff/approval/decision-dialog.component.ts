import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FocusTrapDirective } from '../../core/a11y/focus-trap.directive';
import { formatVnd } from '../../customer/loans/loan.models';
import { DecisionRequest, Outcome, QueueEntry, REASON_CODES, ReasonCode, buildDecision } from './approval.models';

@Component({
  selector: 'app-decision-dialog',
  imports: [FormsModule, FocusTrapDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="backdrop">
      <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="dlg-title" aria-describedby="dlg-desc"
           appFocusTrap (keydown.escape)="cancelled.emit()" data-testid="decision-dialog">
        <h2 id="dlg-title">Quyết định hồ sơ</h2>
        <p id="dlg-desc" data-testid="decision-summary">
          {{ vnd(entry().amount) }} · {{ entry().termMonths }} tháng · điểm {{ entry().score }}
        </p>
        @if (error(); as e) {
          <p role="alert" class="error" data-testid="decision-error">{{ e }}</p>
        }
        <fieldset>
          <legend>Kết quả</legend>
          <label><input type="radio" name="outcome" value="APPROVED" [ngModel]="outcome()" (ngModelChange)="setOutcome($event)"
                        data-testid="decision-outcome-approved" /> Duyệt</label>
          <label><input type="radio" name="outcome" value="REJECTED" [ngModel]="outcome()" (ngModelChange)="setOutcome($event)"
                        data-testid="decision-outcome-rejected" /> Từ chối</label>
        </fieldset>
        @if (outcome() === 'REJECTED') {
          <div class="field">
            <label for="reason">Lý do từ chối</label>
            <select id="reason" [ngModel]="reason()" (ngModelChange)="reason.set($event); touched.set(true)" required
                    [attr.aria-invalid]="reasonMissing()" data-testid="decision-reason-select">
              <option [ngValue]="null">-- Chọn lý do --</option>
              @for (r of reasons; track r.code) {
                <option [ngValue]="r.code">{{ r.label }}</option>
              }
            </select>
            @if (reasonMissing()) {
              <small class="error" data-testid="decision-reason-error">Vui lòng chọn lý do từ chối.</small>
            }
          </div>
        }
        <div class="field">
          <label for="note">Ghi chú nội bộ (không gửi cho khách hàng)</label>
          <textarea id="note" rows="3" maxlength="1000" [ngModel]="note()" (ngModelChange)="note.set($event)"
                    data-testid="decision-note-input"></textarea>
        </div>
        <div class="actions">
          <button type="button" (click)="confirm()" [disabled]="busy()" data-testid="decision-confirm-button">
            {{ busy() ? 'Đang gửi…' : 'Xác nhận' }}
          </button>
          <button type="button" class="secondary" (click)="cancelled.emit()" data-testid="decision-cancel-button">Đóng</button>
        </div>
      </div>
    </div>
  `,
})
export class DecisionDialogComponent {
  readonly entry = input.required<QueueEntry>();
  readonly busy = input(false);
  readonly error = input<string | null>(null);
  readonly submitted = output<DecisionRequest>();
  readonly cancelled = output<void>();

  readonly reasons = REASON_CODES;
  readonly vnd = formatVnd;
  readonly outcome = signal<Outcome>('APPROVED');
  readonly reason = signal<ReasonCode | null>(null);
  readonly note = signal('');
  readonly touched = signal(false);

  setOutcome(o: Outcome): void {
    this.outcome.set(o);
    if (o === 'APPROVED') this.reason.set(null);
  }

  reasonMissing(): boolean {
    return this.outcome() === 'REJECTED' && this.touched() && !this.reason();
  }

  confirm(): void {
    if (this.outcome() === 'REJECTED' && !this.reason()) {
      this.touched.set(true);
      document.getElementById('reason')?.focus();
      return;
    }
    this.submitted.emit(buildDecision(this.outcome(), this.reason(), this.note()));
  }
}
