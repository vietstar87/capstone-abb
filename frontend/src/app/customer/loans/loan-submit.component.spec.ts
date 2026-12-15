import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RuntimeConfigService } from '../../core/config/runtime-config';
import { errorInterceptor } from '../../core/http/error.interceptor';
import { LoanSubmitComponent } from './loan-submit.component';

describe('LoanSubmitComponent', () => {
  it('re-sends the same Idempotency-Key when retrying an unchanged submission after a failure', () => {
    TestBed.configureTestingModule({
      imports: [LoanSubmitComponent],
      providers: [provideHttpClient(withInterceptors([errorInterceptor])), provideHttpClientTesting(), provideRouter([])],
    });
    TestBed.inject(RuntimeConfigService).set({
      issuer: 'x',
      clientId: 'spa',
      api: { customer: '', loan: 'http://loan', scoring: '', approval: '', disbursement: '', notification: '', admin: '' },
    });
    const f = TestBed.createComponent(LoanSubmitComponent);
    f.detectChanges();
    f.componentInstance.form.setValue({
      amount: 50_000_000,
      termMonths: 12,
      purpose: 'Mua xe máy phục vụ đi làm',
      declaredMonthlyIncome: 20_000_000,
    });
    const ctrl = TestBed.inject(HttpTestingController);

    f.componentInstance.submit();
    const r1 = ctrl.expectOne('http://loan/api/v1/loans');
    const key = r1.request.headers.get('Idempotency-Key');
    r1.flush({ code: 'DEPENDENCY_UNAVAILABLE', message: 'm' }, { status: 503, statusText: 'x' });

    f.componentInstance.submit();
    const r2 = ctrl.expectOne('http://loan/api/v1/loans');
    expect(key).toBeTruthy();
    expect(r2.request.headers.get('Idempotency-Key')).toBe(key);
    r2.flush({ code: 'DEPENDENCY_UNAVAILABLE', message: 'm' }, { status: 503, statusText: 'x' });
    expect(f.componentInstance.formError()).toContain('tạm thời');
  });
});
