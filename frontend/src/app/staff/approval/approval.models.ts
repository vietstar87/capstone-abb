export type Band = 'ELIGIBLE' | 'MANUAL_REVIEW' | 'NOT_ELIGIBLE';
export type Outcome = 'APPROVED' | 'REJECTED';
export type ReasonCode = 'INSUFFICIENT_INCOME' | 'HIGH_DEBT_RATIO' | 'INCOMPLETE_INFORMATION' | 'POLICY' | 'OTHER';

export interface QueueEntry {
  loanId: string;
  customerId: string;
  amount: number;
  termMonths: number;
  purpose: string;
  declaredMonthlyIncome: number;
  score: number;
  band: Band;
  queuedAt: string;
}

export interface DecisionRequest {
  outcome: Outcome;
  reasonCode?: ReasonCode;
  note?: string;
}

export interface Decision {
  loanId: string;
  outcome: Outcome;
  reasonCode?: ReasonCode | null;
  decidedBy: string;
  decidedAt: string;
}

export const REASON_CODES: { code: ReasonCode; label: string }[] = [
  { code: 'INSUFFICIENT_INCOME', label: 'Thu nhập không đủ' },
  { code: 'HIGH_DEBT_RATIO', label: 'Tỷ lệ nợ trên thu nhập cao' },
  { code: 'INCOMPLETE_INFORMATION', label: 'Thông tin chưa đầy đủ' },
  { code: 'POLICY', label: 'Không đáp ứng chính sách' },
  { code: 'OTHER', label: 'Lý do khác' },
];

export const BAND_LABELS: Record<Band, string> = {
  ELIGIBLE: 'Đủ điều kiện',
  MANUAL_REVIEW: 'Cần xem xét thủ công',
  NOT_ELIGIBLE: 'Không đủ điều kiện',
};

/** Builds a valid request: reasonCode only when rejecting; blank note omitted. */
export function buildDecision(outcome: Outcome, reasonCode: ReasonCode | null, note: string): DecisionRequest {
  const req: DecisionRequest = { outcome };
  if (outcome === 'REJECTED' && reasonCode) req.reasonCode = reasonCode;
  const n = note.trim();
  if (n) req.note = n;
  return req;
}
