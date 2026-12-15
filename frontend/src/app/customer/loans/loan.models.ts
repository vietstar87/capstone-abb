export type LoanStatus =
  | 'PENDING'
  | 'SCORING'
  | 'WAITING_APPROVAL'
  | 'APPROVED'
  | 'REJECTED'
  | 'CANCELLED'
  | 'FAILED';

export interface StatusHistoryEntry {
  fromStatus?: LoanStatus | null;
  toStatus: LoanStatus;
  occurredAt: string;
}

export interface LoanTimelineNote {
  kind: string;
  occurredAt: string;
}

/** Customer view of a loan: never carries a credit score (BR-09). */
export interface Loan {
  id: string;
  customerId: string;
  amount: number;
  termMonths: number;
  purpose: string;
  declaredMonthlyIncome: number;
  currency: 'VND';
  status: LoanStatus;
  createdAt: string;
  updatedAt: string;
  closedAt?: string | null;
  history?: StatusHistoryEntry[];
  timeline?: LoanTimelineNote[];
}

export interface SubmitLoanRequest {
  amount: number;
  termMonths: number;
  purpose: string;
  declaredMonthlyIncome: number;
  currency: 'VND';
}

export const STATUS_LABELS: Record<LoanStatus, string> = {
  PENDING: 'Đã tiếp nhận',
  SCORING: 'Đang chấm điểm',
  WAITING_APPROVAL: 'Chờ duyệt',
  APPROVED: 'Đã duyệt',
  REJECTED: 'Bị từ chối',
  CANCELLED: 'Đã huỷ',
  FAILED: 'Xử lý lỗi',
};

export function statusLabel(s: LoanStatus): string {
  return STATUS_LABELS[s] ?? s;
}

export function formatVnd(n: number): string {
  return new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 0 }).format(n);
}

export const CANCELLABLE: readonly LoanStatus[] = ['PENDING', 'SCORING'];

/** Cancel is offered only while the loan is still PENDING or SCORING (BR-03); there is no edit action anywhere. */
export function canCancelLoan(status: LoanStatus): boolean {
  return CANCELLABLE.includes(status);
}
