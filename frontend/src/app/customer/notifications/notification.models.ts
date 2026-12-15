export type NotificationType = 'APPROVED' | 'REJECTED' | 'DISBURSED' | 'DISBURSEMENT_COMPENSATED' | 'LOAN_FAILED';

export interface AppNotification {
  id: string;
  customerId: string;
  loanId: string;
  type: NotificationType;
  content: string;
  /** SIMULATED channel: nothing is really sent by SMS/email. */
  simulated: boolean;
  createdAt: string;
  readAt?: string | null;
}

export interface NotificationList {
  items: AppNotification[];
  unreadCount: number;
}

export const NOTIFICATION_TYPE_LABELS: Record<NotificationType, string> = {
  APPROVED: 'Hồ sơ được duyệt',
  REJECTED: 'Hồ sơ bị từ chối',
  DISBURSED: 'Đã giải ngân',
  DISBURSEMENT_COMPENSATED: 'Giải ngân được hoàn tác',
  LOAN_FAILED: 'Hồ sơ xử lý lỗi',
};

export function notificationTypeLabel(t: NotificationType): string {
  return NOTIFICATION_TYPE_LABELS[t] ?? t;
}

export function isUnread(n: AppNotification): boolean {
  return !n.readAt;
}

/** Number of unread items; used for the badge when the server count is not available. */
export function countUnread(items: readonly AppNotification[]): number {
  return items.filter(isUnread).length;
}

/** Returns a copy of the list with one item marked read; the unread count never goes below zero or double-decrements. */
export function markReadLocally(list: NotificationList, updated: AppNotification): NotificationList {
  let changed = false;
  const items = list.items.map((n) => {
    if (n.id !== updated.id) return n;
    if (isUnread(n) && !isUnread(updated)) changed = true;
    return updated;
  });
  return { items, unreadCount: changed ? Math.max(0, list.unreadCount - 1) : list.unreadCount };
}

/** Text for the nav badge's accessible name. */
export function badgeLabel(count: number): string {
  return count > 0 ? `${count} thông báo chưa đọc` : 'Không có thông báo chưa đọc';
}

/** Badge shows "99+" above 99. */
export function badgeText(count: number): string {
  return count > 99 ? '99+' : String(count);
}
