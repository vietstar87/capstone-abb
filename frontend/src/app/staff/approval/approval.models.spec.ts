import { buildDecision } from './approval.models';

describe('buildDecision', () => {
  it('omits reasonCode when approving and blank notes', () => {
    expect(buildDecision('APPROVED', 'POLICY', '  ')).toEqual({ outcome: 'APPROVED' });
  });
  it('includes reasonCode and trimmed note when rejecting', () => {
    expect(buildDecision('REJECTED', 'POLICY', ' x ')).toEqual({ outcome: 'REJECTED', reasonCode: 'POLICY', note: 'x' });
  });
});
