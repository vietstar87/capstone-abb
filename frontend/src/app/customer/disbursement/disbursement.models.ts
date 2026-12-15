export type DisbursementStatus = 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'COMPENSATED';

export interface Disbursement {
  id: string;
  loanId: string;
  customerId: string;
  amount: number;
  status: DisbursementStatus;
  failureReason?: string | null;
  simulated: boolean;
  createdAt?: string;
  updatedAt?: string;
}

export const DISBURSEMENT_LABELS: Record<DisbursementStatus, string> = {
  PROCESSING: 'Đang giải ngân',
  SUCCEEDED: 'Giải ngân thành công',
  FAILED: 'Giải ngân thất bại',
  COMPENSATED: 'Đã hoàn tác giải ngân',
};

export function disbursementLabel(s: DisbursementStatus): string {
  return DISBURSEMENT_LABELS[s] ?? s;
}
