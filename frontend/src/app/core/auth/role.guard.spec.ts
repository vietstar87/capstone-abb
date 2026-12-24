import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { AuthService, decodeRoles } from './auth.service';
import { decideAccess, homeFor, roleGuard } from './role.guard';

function token(roles: string[]): string {
  const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `${b64({ alg: 'none' })}.${b64({ realm_access: { roles } })}.sig`;
}

describe('role guard', () => {
  it('decideAccess', () => {
    expect(decideAccess(false, [], 'CUSTOMER')).toBe('login');
    expect(decideAccess(true, ['OFFICER'], 'CUSTOMER')).toBe('forbidden');
    expect(decideAccess(true, ['CUSTOMER'], 'CUSTOMER')).toBe('allow');
    expect(decideAccess(true, ['CUSTOMER'], 'ADMIN')).toBe('forbidden');
  });

  it('decodes realm roles from the access token and tolerates garbage', () => {
    expect(decodeRoles(token(['CUSTOMER', 'x']))).toEqual(['CUSTOMER', 'x']);
    expect(decodeRoles('garbage')).toEqual([]);
    expect(decodeRoles(null)).toEqual([]);
  });

  it('homeFor routes by role', () => {
    expect(homeFor(['OFFICER'])).toBe('/staff/approval');
    expect(homeFor(['ADMIN'])).toBe('/admin');
    expect(homeFor(['CUSTOMER'])).toBe('/customer/loans');
    expect(homeFor([])).toBeNull();
  });

  function run(authenticated: boolean, roles: string[], required: 'CUSTOMER' | 'OFFICER' | 'ADMIN') {
    const login = jasmine.createSpy('login');
    TestBed.configureTestingModule({
      providers: [{ provide: AuthService, useValue: { isAuthenticated: authenticated, roles, login } }],
    });
    const result = TestBed.runInInjectionContext(() =>
      roleGuard(required)({} as ActivatedRouteSnapshot, { url: '/staff/approval' } as RouterStateSnapshot),
    );
    return { result, login };
  }

  it('starts login with the return url when unauthenticated', () => {
    const { result, login } = run(false, [], 'OFFICER');
    expect(result).toBeFalse();
    expect(login).toHaveBeenCalledWith('/staff/approval');
  });

  it('customer cannot enter the officer area', () => {
    const { result } = run(true, ['CUSTOMER'], 'OFFICER');
    expect(result instanceof UrlTree).toBeTrue();
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/forbidden');
  });

  it('officer enters the officer area', () => {
    expect(run(true, ['OFFICER'], 'OFFICER').result).toBeTrue();
  });
});
