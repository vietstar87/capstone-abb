import { Injectable } from '@angular/core';

export interface RuntimeConfig {
  issuer: string;
  clientId: string;
  api: {
    customer: string;
    loan: string;
    scoring: string;
    approval: string;
    disbursement: string;
    notification: string;
    admin: string;
  };
}

/** Loaded once at startup from /config.json so the same image runs in every environment. */
@Injectable({ providedIn: 'root' })
export class RuntimeConfigService {
  private cfg?: RuntimeConfig;

  get value(): RuntimeConfig {
    if (!this.cfg) {
      throw new Error('Runtime config not loaded');
    }
    return this.cfg;
  }

  set(cfg: RuntimeConfig): void {
    this.cfg = cfg;
  }

  async load(url = 'config.json'): Promise<void> {
    const res = await fetch(url, { cache: 'no-store' });
    if (!res.ok) {
      throw new Error(`Cannot load ${url}: ${res.status}`);
    }
    this.cfg = (await res.json()) as RuntimeConfig;
  }

  /** Base URLs of every API the SPA talks to (bearer token is attached only to these). */
  apiBases(): string[] {
    return Object.values(this.value.api);
  }
}
