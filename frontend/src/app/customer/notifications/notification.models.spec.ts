import { AppNotification, NotificationList, badgeText, countUnread, markReadLocally } from './notification.models';

const n = (id: string, readAt: string | null = null): AppNotification => ({
  id, customerId: 'c', loanId: 'l', type: 'APPROVED', content: 'x', simulated: true, createdAt: 't', readAt,
});

describe('notification unread logic', () => {
  it('counts only unread items', () => {
    expect(countUnread([n('1'), n('2', 't'), n('3')])).toBe(2);
  });

  it('decrements unread once when marking read, never below zero', () => {
    const list: NotificationList = { items: [n('1'), n('2')], unreadCount: 2 };
    const once = markReadLocally(list, n('1', 'now'));
    expect(once.unreadCount).toBe(1);
    expect(markReadLocally(once, n('1', 'now')).unreadCount).toBe(1);
    expect(markReadLocally({ items: [n('1')], unreadCount: 0 }, n('1', 'now')).unreadCount).toBe(0);
  });

  it('caps the badge text at 99+', () => {
    expect(badgeText(5)).toBe('5');
    expect(badgeText(100)).toBe('99+');
  });
});
