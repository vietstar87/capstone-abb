import { OAuthStorage } from 'angular-oauth2-oidc';

/** Only these survive the redirect to Keycloak; they carry no credentials. */
const TRANSIENT_KEYS = ['nonce', 'PKCE_verifier'];

/**
 * OAuthStorage that keeps tokens in memory only. `nonce` and `PKCE_verifier` go to
 * sessionStorage (needed across the login redirect) and are deleted after the code exchange.
 */
export class MemoryOAuthStorage implements OAuthStorage {
  private readonly data = new Map<string, string>();

  constructor(private readonly session: Storage = sessionStorage) {}

  getItem(key: string): string | null {
    if (TRANSIENT_KEYS.includes(key)) {
      return this.session.getItem(key);
    }
    return this.data.get(key) ?? null;
  }

  setItem(key: string, value: string): void {
    if (TRANSIENT_KEYS.includes(key)) {
      this.session.setItem(key, value);
    } else {
      this.data.set(key, value);
    }
  }

  removeItem(key: string): void {
    if (TRANSIENT_KEYS.includes(key)) {
      this.session.removeItem(key);
    } else {
      this.data.delete(key);
    }
  }

  /** Called right after the authorization-code exchange. */
  clearTransient(): void {
    TRANSIENT_KEYS.forEach((k) => this.session.removeItem(k));
  }
}
