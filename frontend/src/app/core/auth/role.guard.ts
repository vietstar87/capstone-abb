import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { AuthService, Role } from './auth.service';

export type AccessDecision = 'allow' | 'login' | 'forbidden';

export function decideAccess(authenticated: boolean, roles: readonly string[], required: Role): AccessDecision {
  if (!authenticated) {
    return 'login';
  }
  return roles.includes(required) ? 'allow' : 'forbidden';
}

/** Where a signed-in user lands: officer area, admin area, otherwise customer area. */
export function homeFor(roles: readonly string[]): string | null {
  if (roles.includes('OFFICER')) return '/staff/approval';
  if (roles.includes('ADMIN')) return '/admin';
  if (roles.includes('CUSTOMER')) return '/customer/loans';
  return null;
}

export function roleGuard(required: Role): CanActivateFn {
  return (_route, state): boolean | UrlTree => {
    const auth = inject(AuthService);
    const decision = decideAccess(auth.isAuthenticated, auth.roles, required);
    if (decision === 'allow') {
      return true;
    }
    if (decision === 'login') {
      auth.login(state.url);
      return false;
    }
    return inject(Router).createUrlTree(['/forbidden']);
  };
}

export const homeGuard: CanActivateFn = (_route, state): boolean | UrlTree => {
  const auth = inject(AuthService);
  if (!auth.isAuthenticated) {
    auth.login(state.url);
    return false;
  }
  return inject(Router).createUrlTree([homeFor(auth.roles) ?? '/forbidden']);
};
