import { IdempotencyKeyHolder } from './idempotency';
import { SubmitLoanRequest } from './loan.models';

const req: SubmitLoanRequest = {
  amount: 50_000_000,
  termMonths: 12,
  purpose: 'Mua xe máy phục vụ đi làm',
  declaredMonthlyIncome: 20_000_000,
  currency: 'VND',
};

describe('IdempotencyKeyHolder', () => {
  it('generates keys valid for the API (16-64 chars of [A-Za-z0-9_-])', () => {
    const k = new IdempotencyKeyHolder().acquire(req);
    expect(k).toMatch(/^[A-Za-z0-9_-]{16,64}$/);
  });

  it('reuses the key for a retry of the same submission', () => {
    const h = new IdempotencyKeyHolder();
    const k = h.acquire(req);
    expect(h.acquire({ ...req, purpose: '  ' + req.purpose + ' ' })).toBe(k);
  });

  it('uses a new key when the payload changes', () => {
    const h = new IdempotencyKeyHolder();
    expect(h.acquire({ ...req, amount: 60_000_000 })).not.toBe(h.acquire(req));
  });

  it('uses a new key after a completed submission', () => {
    const h = new IdempotencyKeyHolder();
    const k = h.acquire(req);
    h.complete();
    expect(h.acquire(req)).not.toBe(k);
  });
});
