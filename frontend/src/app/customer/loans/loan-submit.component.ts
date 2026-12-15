import { ChangeDetectionStrategy, Component, ElementRef, inject, signal, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Announcer } from '../../core/a11y/announcer.service';
import { ApiError, describeError } from '../../core/http/api-error';
import { IdempotencyKeyHolder } from './idempotency';
import { LoanApi } from './loan.api';
import { SubmitLoanRequest } from './loan.models';

@Component({
  selector: 'app-loan-submit',
  imports: [ReactiveFormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p><a routerLink="/customer/loans" data-testid="loan-back-link">← Danh sách hồ sơ</a></p>
    <h1 id="submit-title">Gửi hồ sơ vay</h1>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate aria-labelledby="submit-title" data-testid="loan-form">
      @if (formError(); as fe) {
        <p role="alert" class="error" #errorBox tabindex="-1" data-testid="loan-form-error">{{ fe }}</p>
      }

      <div class="field">
        <label for="amount">Số tiền vay (VND)</label>
        <input id="amount" type="number" formControlName="amount" inputmode="numeric" required
               aria-describedby="amount-hint amount-err" [attr.aria-invalid]="invalid('amount')"
               data-testid="loan-amount-input" />
        <small id="amount-hint">Từ 10.000.000 đến 2.000.000.000</small>
        @if (invalid('amount')) {<small id="amount-err" class="error" data-testid="loan-amount-error">{{ msg('amount') }}</small>}
      </div>

      <div class="field">
        <label for="termMonths">Kỳ hạn (tháng)</label>
        <input id="termMonths" type="number" formControlName="termMonths" inputmode="numeric" required
               aria-describedby="term-hint term-err" [attr.aria-invalid]="invalid('termMonths')"
               data-testid="loan-term-input" />
        <small id="term-hint">Từ 6 đến 60 tháng</small>
        @if (invalid('termMonths')) {<small id="term-err" class="error" data-testid="loan-term-error">{{ msg('termMonths') }}</small>}
      </div>

      <div class="field">
        <label for="purpose">Mục đích vay</label>
        <textarea id="purpose" formControlName="purpose" rows="3" required
                  aria-describedby="purpose-hint purpose-err" [attr.aria-invalid]="invalid('purpose')"
                  data-testid="loan-purpose-input"></textarea>
        <small id="purpose-hint">Từ 10 đến 500 ký tự</small>
        @if (invalid('purpose')) {<small id="purpose-err" class="error" data-testid="loan-purpose-error">{{ msg('purpose') }}</small>}
      </div>

      <div class="field">
        <label for="declaredMonthlyIncome">Thu nhập hàng tháng (VND)</label>
        <input id="declaredMonthlyIncome" type="number" formControlName="declaredMonthlyIncome" inputmode="numeric" required
               aria-describedby="income-hint income-err" [attr.aria-invalid]="invalid('declaredMonthlyIncome')"
               data-testid="loan-income-input" />
        <small id="income-hint">Từ 5.000.000 đến 500.000.000</small>
        @if (invalid('declaredMonthlyIncome')) {<small id="income-err" class="error" data-testid="loan-income-error">{{ msg('declaredMonthlyIncome') }}</small>}
      </div>

      <button type="submit" [disabled]="submitting()" data-testid="loan-submit-button">
        {{ submitting() ? 'Đang gửi…' : 'Gửi hồ sơ' }}
      </button>
    </form>
  `,
})
export class LoanSubmitComponent {
  private readonly fb = inject(FormBuilder);
  private readonly api = inject(LoanApi);
  private readonly router = inject(Router);
  private readonly announcer = inject(Announcer);
  private readonly keys = new IdempotencyKeyHolder();
  private readonly errorBox = viewChild<ElementRef<HTMLElement>>('errorBox');

  readonly submitting = signal(false);
  readonly formError = signal<string | null>(null);
  private readonly serverFieldErrors = signal<Record<string, string>>({});

  readonly form = this.fb.nonNullable.group({
    amount: [null as number | null, [Validators.required, Validators.min(10_000_000), Validators.max(2_000_000_000)]],
    termMonths: [null as number | null, [Validators.required, Validators.min(6), Validators.max(60)]],
    purpose: ['', [Validators.required, Validators.minLength(10), Validators.maxLength(500)]],
    declaredMonthlyIncome: [null as number | null, [Validators.required, Validators.min(5_000_000), Validators.max(500_000_000)]],
  });

  invalid(name: string): boolean {
    const c = this.form.get(name)!;
    return (c.invalid && (c.touched || c.dirty)) || !!this.serverFieldErrors()[name];
  }

  msg(name: string): string {
    const server = this.serverFieldErrors()[name];
    if (server) return server;
    const e = this.form.get(name)!.errors ?? {};
    if (e['required']) return 'Trường này là bắt buộc.';
    if (e['min']) return `Giá trị tối thiểu là ${e['min'].min.toLocaleString('vi-VN')}.`;
    if (e['max']) return `Giá trị tối đa là ${e['max'].max.toLocaleString('vi-VN')}.`;
    if (e['minlength']) return `Cần tối thiểu ${e['minlength'].requiredLength} ký tự.`;
    if (e['maxlength']) return `Tối đa ${e['maxlength'].requiredLength} ký tự.`;
    return 'Giá trị không hợp lệ.';
  }

  /** Builds the request from the form; the key is reused while the payload is unchanged. */
  buildRequest(): SubmitLoanRequest {
    const v = this.form.getRawValue();
    return {
      amount: Number(v.amount),
      termMonths: Number(v.termMonths),
      purpose: v.purpose.trim(),
      declaredMonthlyIncome: Number(v.declaredMonthlyIncome),
      currency: 'VND',
    };
  }

  submit(): void {
    this.serverFieldErrors.set({});
    this.formError.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.announcer.announce('Biểu mẫu có lỗi, vui lòng kiểm tra lại.', 'assertive');
      const first = document.querySelector<HTMLElement>('[aria-invalid="true"]');
      first?.focus();
      return;
    }
    const request = this.buildRequest();
    const key = this.keys.acquire(request);
    this.submitting.set(true);
    this.api.submit(request, key).subscribe({
      next: (loan) => {
        this.keys.complete();
        this.submitting.set(false);
        this.announcer.announce('Đã gửi hồ sơ vay.');
        void this.router.navigate(['/customer/loans', loan.id]);
      },
      error: (e: ApiError) => {
        this.submitting.set(false);
        this.handleError(e);
      },
    });
  }

  private handleError(e: ApiError): void {
    if (e.status === 400 && e.fieldErrors.length) {
      const map: Record<string, string> = {};
      for (const fe of e.fieldErrors) {
        map[fe.field.split('.').pop()!] = fe.reason;
      }
      this.serverFieldErrors.set(map);
    }
    const text = describeError(e) + (e.traceId ? ` (mã vết: ${e.traceId})` : '');
    this.formError.set(text);
    this.announcer.announce(text, 'assertive');
    setTimeout(() => this.errorBox()?.nativeElement.focus());
  }
}
