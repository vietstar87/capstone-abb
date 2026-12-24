import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { FocusTrapDirective } from './focus-trap.directive';

/** Modal yes/no confirmation with focus trap, Esc to dismiss and focus restoration (via appFocusTrap). */
@Component({
  selector: 'app-confirm-dialog',
  imports: [FocusTrapDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="backdrop">
      <div class="dialog" role="alertdialog" aria-modal="true" aria-labelledby="confirm-title" aria-describedby="confirm-desc"
           appFocusTrap (keydown.escape)="dismissed.emit()" [attr.data-testid]="testId()">
        <h2 id="confirm-title">{{ title() }}</h2>
        <p id="confirm-desc">{{ message() }}</p>
        <div class="actions">
          <button type="button" [class.danger]="danger()" (click)="confirmed.emit()" [disabled]="busy()" [attr.data-testid]="testId() + '-confirm'">
            {{ busy() ? 'Đang xử lý…' : confirmLabel() }}
          </button>
          <button type="button" class="secondary" (click)="dismissed.emit()" [attr.data-testid]="testId() + '-dismiss'">Không</button>
        </div>
      </div>
    </div>
  `,
})
export class ConfirmDialogComponent {
  readonly title = input.required<string>();
  readonly message = input.required<string>();
  readonly confirmLabel = input('Xác nhận');
  readonly busy = input(false);
  /** Irreversible action: the confirm button uses the danger style. */
  readonly danger = input(false);
  readonly testId = input('confirm-dialog');
  readonly confirmed = output<void>();
  readonly dismissed = output<void>();
}
