import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../auth/auth.service';
import { ApiError, describeError, toApiError } from './api-error';
import { errorInterceptor } from './error.interceptor';

describe('errorInterceptor', () => {
  let http: HttpClient;
  let ctrl: HttpTestingController;
  const login = jasmine.createSpy('login');

  beforeEach(() => {
    login.calls.reset();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { login } },
      ],
    });
    http = TestBed.inject(HttpClient);
    ctrl = TestBed.inject(HttpTestingController);
  });

  function fail(status: number, body: object | string): ApiError {
    let err!: ApiError;
    http.get('/x').subscribe({ error: (e) => (err = e) });
    ctrl.expectOne('/x').flush(body, { status, statusText: 'x' });
    return err;
  }

  it('maps the error envelope including fieldErrors and traceId', () => {
    const e = fail(400, {
      code: 'VALIDATION_FAILED',
      message: 'bad',
      traceId: 't-1',
      timestamp: 'now',
      fieldErrors: [{ field: 'loan.amount', reason: 'too small' }],
    });
    expect(e.status).toBe(400);
    expect(e.code).toBe('VALIDATION_FAILED');
    expect(e.traceId).toBe('t-1');
    expect(e.fieldErrors).toEqual([{ field: 'loan.amount', reason: 'too small' }]);
  });

  it('gives a safe generic error for non-envelope bodies (no leak)', () => {
    const e = fail(503, '<html>nginx stack</html>');
    expect(e.code).toBe('DEPENDENCY_UNAVAILABLE');
    expect(e.message).not.toContain('nginx');
  });

  it('starts login on 401', () => {
    fail(401, { code: 'UNAUTHENTICATED', message: 'x', traceId: 't', timestamp: 'n' });
    expect(login).toHaveBeenCalled();
  });

  it('does not log in on 409', () => {
    fail(409, { code: 'ALREADY_DECIDED', message: 'x' });
    expect(login).not.toHaveBeenCalled();
  });

  it('describeError gives Vietnamese guidance for known codes and falls back to the message', () => {
    expect(describeError(toApiError(409, { code: 'ALREADY_DECIDED', message: 'm' }))).toContain('đã được quyết định');
    expect(describeError(toApiError(403, { code: 'SELF_DECISION', message: 'm' }))).toContain('chính mình');
    expect(describeError(toApiError(400, { code: 'UNKNOWN_X', message: 'giữ nguyên' }))).toBe('giữ nguyên');
  });
});
