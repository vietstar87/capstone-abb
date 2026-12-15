import { ApiError, describeError } from '../../core/http/api-error';

export type AdminRole = 'CUSTOMER' | 'OFFICER' | 'ADMIN';
export const ADMIN_ROLES: readonly AdminRole[] = ['CUSTOMER', 'OFFICER', 'ADMIN'];

export interface Account {
  subject: string;
  username: string;
  email?: string;
  enabled: boolean;
  roles: AdminRole[];
}

export interface CreateAccountRequest {
  username: string;
  email: string;
  fullName: string;
  password: string;
  temporary: boolean;
  role: AdminRole;
}

export type Band = 'ELIGIBLE' | 'MANUAL_REVIEW' | 'NOT_ELIGIBLE';

export interface LoanOverview {
  loanId: string;
  customerId: string;
  amount: number;
  termMonths: number;
  status: string;
  score?: number | null;
  band?: Band | null;
  decidedBy?: string | null;
  failureClaim?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface FailedEvent {
  id: number;
  topic: string;
  partition: number;
  offset: number;
  eventId?: string | null;
  loanId?: string | null;
  consumerGroup: string;
  payload?: Record<string, unknown>;
  exception: string;
  seenAt: string;
}

export interface PermissionLogEntry {
  id: number;
  actor: string;
  targetSubject: string;
  action: 'GRANT' | 'REVOKE' | 'CREATE' | 'DISABLE';
  role?: AdminRole | null;
  result: 'OK' | 'REJECTED';
  reason?: string | null;
  at: string;
}

export interface ReplayLogEntry {
  id: number;
  actor: string;
  failedEventId: number;
  loanId?: string | null;
  result: 'REPLAYED' | 'REFUSED';
  reason?: string | null;
  at: string;
}

export const BAND_LABELS: Record<Band, string> = {
  ELIGIBLE: 'Đủ điều kiện',
  MANUAL_REVIEW: 'Cần xét duyệt thủ công',
  NOT_ELIGIBLE: 'Không đủ điều kiện',
};

export function bandText(b: Band | null | undefined): string {
  return b ? (BAND_LABELS[b] ?? b) : '—';
}

/** Account-management error text; ROLE_CONFLICT here means the grant was rolled back (BR-07, layer 1). */
export function accountErrorMessage(e: ApiError): string {
  if (e.code === 'ROLE_CONFLICT') {
    return 'Không thể cấp quyền: một tài khoản không được đồng thời có vai trò OFFICER và ADMIN (BR-07). Quyền vừa cấp đã được hoàn tác.';
  }
  if (e.status === 404) return 'Không tìm thấy tài khoản với mã (subject) này.';
  return describeError(e);
}

/** A replay refused by the server with 409 REPLAY_NOT_ALLOWED, or other failure. */
export function replayErrorMessage(e: ApiError): string {
  if (e.code === 'REPLAY_NOT_ALLOWED') {
    return `Không thể phát lại event này: ${e.message}`;
  }
  if (e.status === 404) return 'Event lỗi không còn tồn tại.';
  return describeError(e);
}

/** Outcome line for a replay-log entry returned by POST replay (200 can still carry REFUSED). */
export function replayOutcomeText(r: ReplayLogEntry): { ok: boolean; text: string } {
  return r.result === 'REPLAYED'
    ? { ok: true, text: `Đã phát lại event #${r.failedEventId}.` }
    : { ok: false, text: `Từ chối phát lại event #${r.failedEventId}${r.reason ? ': ' + r.reason : '.'}` };
}

/** Replaces (or prepends) an account in the session list by subject. */
export function upsertAccount(list: readonly Account[], a: Account): Account[] {
  const i = list.findIndex((x) => x.subject === a.subject);
  if (i < 0) return [a, ...list];
  const copy = [...list];
  copy[i] = a;
  return copy;
}

export const UUID_RE = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;
