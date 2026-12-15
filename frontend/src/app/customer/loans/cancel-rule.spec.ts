import { LoanStatus, canCancelLoan } from './loan.models';

describe('canCancelLoan', () => {
  it('allows cancel only in PENDING and SCORING', () => {
    const all: LoanStatus[] = ['PENDING', 'SCORING', 'WAITING_APPROVAL', 'APPROVED', 'REJECTED', 'CANCELLED', 'FAILED'];
    expect(all.filter(canCancelLoan)).toEqual(['PENDING', 'SCORING']);
  });
});
