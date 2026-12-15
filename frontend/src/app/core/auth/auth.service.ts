import { Injectable, Injector, inject } from '@angular/core';
import { Router } from '@angular/router';
import { OAuthService, OAuthStorage } from 'angular-oauth2-oidc';
import { RuntimeConfigService } from '../config/runtime-config';
import { buildAuthConfig } from './auth.config';
import { MemoryOAuthStorage } from './memory-oauth-storage';

export type Role = 'CUSTOMER' | 'OFFICER' | 'ADMIN';

export function decodeRoles(accessToken: string | null): string[] {
  if (!accessToken) {
    return [];
  }
  try {
    const payload = accessToken.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const json = decodeURIComponent(
      atob(payload)
        .split('')
        .map((c) => '%' + c.charCodeAt(0).toString(16).padStart(2, '0'))
        .join(''),
    );
    const roles = (JSON.parse(json) as { realm_access?: { roles?: string[] } }).realm_access?.roles;
    return Array.isArray(roles) ? roles : [];
  } catch {
    return [];
  }
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly oauth = inject(OAuthService);
  private readonly storage = inject(OAuthStorage);
  private readonly config = inject(RuntimeConfigService);
  private readonly injector = inject(Injector);

  /** Runs at app start (APP_INITIALIZER): discovery + code exchange when returning from Keycloak. */
  async init(): Promise<void> {
    this.oauth.configure(buildAuthConfig(this.config.value));
    await this.oauth.loadDiscoveryDocumentAndTryLogin();
    if (this.storage instanceof MemoryOAuthStorage) {
      this.storage.clearTransient();
    }
    if (this.isAuthenticated) {
      this.oauth.setupAutomaticSilentRefresh();
      const target = this.oauth.state ? decodeURIComponent(this.oauth.state) : null;
      if (target && target.startsWith('/')) {
        // Deferred: the router is not ready inside the initializer.
        queueMicrotask(() => void this.injector.get(Router).navigateByUrl(target));
      }
    }
    this.oauth.events.subscribe((e) => {
      if (e.type === 'token_refresh_error' || e.type === 'session_terminated') {
        this.login(window.location.pathname);
      }
    });
  }

  get isAuthenticated(): boolean {
    return this.oauth.hasValidAccessToken();
  }

  get roles(): string[] {
    return decodeRoles(this.oauth.getAccessToken());
  }

  hasRole(role: Role): boolean {
    return this.roles.includes(role);
  }

  get accessToken(): string {
    return this.oauth.getAccessToken();
  }

  get username(): string {
    const claims = this.oauth.getIdentityClaims() as { preferred_username?: string; name?: string } | null;
    return claims?.name ?? claims?.preferred_username ?? '';
  }

  login(returnUrl = '/'): void {
    this.oauth.initCodeFlow(encodeURIComponent(returnUrl));
  }

  logout(): void {
    this.oauth.logOut();
  }
}
