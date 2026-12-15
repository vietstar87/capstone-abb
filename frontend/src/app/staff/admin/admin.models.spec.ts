import { ApiError } from '../../core/http/api-error';
import { Account, accountErrorMessage, replayErrorMessage, replayOutcomeText, upsertAccount } from './admin.models';

const err = (status: number, code: string, message = 'm'): ApiError => ({ status, code, message, fieldErrors: [] });

describe('admin models', () => {
  it('shows role conflict as a rolled-back grant', () => {
    const t = accountErrorMessage(err(409, 'ROLE_CONFLICT'));
    expect(t).toContain('OFFICER');
    expect(t).toContain('ADMIN');
    expect(t).toContain('hoàn tác');
  });

  it('falls back to the envelope message for other account errors', () => {
    expect(accountErrorMessage(err(400, 'VALIDATION_FAILED', 'sai dữ liệu'))).toBe('sai dữ liệu');
    expect(accountErrorMessage(err(404, 'NOT_FOUND'))).toContain('Không tìm thấy');
  });

  it('shows the server reason when replay is refused with 409', () => {
    expect(replayErrorMessage(err(409, 'REPLAY_NOT_ALLOWED', 'hồ sơ đã FAILED'))).toContain('hồ sơ đã FAILED');
  });

  it('treats a REFUSED replay log entry as a failure outcome', () => {
    const base = { id: 1, actor: 'a', failedEventId: 7, at: 'x' };
    expect(replayOutcomeText({ ...base, result: 'REPLAYED' }).ok).toBeTrue();
    const refused = replayOutcomeText({ ...base, result: 'REFUSED', reason: 'thiếu loanId' });
    expect(refused.ok).toBeFalse();
    expect(refused.text).toContain('thiếu loanId');
  });

  it('upserts accounts by subject', () => {
    const a: Account = { subject: 's1', username: 'u', enabled: true, roles: ['OFFICER'] };
    const list = upsertAccount([], a);
    const updated = upsertAccount(list, { ...a, enabled: false });
    expect(updated.length).toBe(1);
    expect(updated[0].enabled).toBeFalse();
  });
});
