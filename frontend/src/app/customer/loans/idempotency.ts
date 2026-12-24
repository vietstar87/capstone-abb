import { SubmitLoanRequest } from './loan.models';

/** 16-64 chars of [A-Za-z0-9_-] as required by the loan API. */
export function newIdempotencyKey(): string {
  return 'loan-' + crypto.randomUUID();
}

function canonical(p: SubmitLoanRequest): string {
  return JSON.stringify([p.amount, p.termMonths, p.purpose.trim(), p.declaredMonthlyIncome, p.currency]);
}

/**
 * Holds the Idempotency-Key of the submission in flight. A retry of the same payload
 * (after a timeout/5xx/network error) reuses the key; an edited payload or a finished
 * submission gets a fresh one.
 */
export class IdempotencyKeyHolder {
  private key?: string;
  private payload?: string;

  acquire(request: SubmitLoanRequest): string {
    const c = canonical(request);
    if (!this.key || this.payload !== c) {
      this.key = newIdempotencyKey();
      this.payload = c;
    }
    return this.key;
  }

  /** Call after a definitive success so the next submission is a new one. */
  complete(): void {
    this.key = undefined;
    this.payload = undefined;
  }
}
