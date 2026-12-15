import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Announcer } from '../../core/a11y/announcer.service';
import { ApiError, describeError } from '../../core/http/api-error';
import { NotificationApi } from './notification.api';
import {
  AppNotification,
  NotificationList,
  isUnread,
  markReadLocally,
  notificationTypeLabel,
} from './notification.models';
import { NotificationStore } from './notification.store';

@Component({
  selector: 'app-notification-list',
  imports: [DatePipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 id="notif-title">Thông báo</h1>
    <p class="muted" data-testid="notif-simulated-note">
      Thông báo chỉ hiển thị trong ứng dụng (kênh gửi SMS/email là MÔ PHỎNG, không gửi thật).
    </p>
    @if (actionError(); as ae) {
      <p role="alert" class="error" data-testid="notif-action-error">{{ ae }}</p>
    }
    @if (loading()) {
      <p role="status" data-testid="notif-loading">Đang tải thông báo…</p>
    } @else if (error(); as e) {
      <div role="alert" class="error" data-testid="notif-error">
        <p>{{ e }}</p>
        <button type="button" (click)="load()" data-testid="notif-retry">Thử lại</button>
      </div>
    } @else if (list().items.length === 0) {
      <p data-testid="notif-empty">Bạn chưa có thông báo nào.</p>
    } @else {
      <p data-testid="notif-unread-count" role="status">Chưa đọc: {{ list().unreadCount }}</p>
      <ul class="plain" aria-labelledby="notif-title" data-testid="notif-list">
        @for (n of list().items; track n.id) {
          <li [attr.data-testid]="'notif-item-' + n.id" [class.unread]="unread(n)">
            <strong>{{ typeLabel(n) }}</strong>
            @if (unread(n)) {
              <span class="chip" data-testid="notif-unread-chip">Mới</span>
            }
            @if (n.simulated) {
              <span class="chip" data-testid="notif-simulated-chip">Mô phỏng</span>
            }
            <p>{{ n.content }}</p>
            <p class="muted">{{ n.createdAt | date: 'dd/MM/yyyy HH:mm' }}</p>
            <p>
              <a [routerLink]="['/customer/loans', n.loanId]" [attr.data-testid]="'notif-loan-link-' + n.id">Xem hồ sơ</a>
              @if (n.type === 'DISBURSED' || n.type === 'DISBURSEMENT_COMPENSATED' || n.type === 'APPROVED') {
                ·
                <a [routerLink]="['/customer/loans', n.loanId, 'disbursement']" [attr.data-testid]="'notif-disb-link-' + n.id">
                  Kết quả giải ngân
                </a>
              }
              @if (unread(n)) {
                <button type="button" class="secondary" (click)="markRead(n)" [disabled]="busyId() === n.id"
                        [attr.aria-label]="'Đánh dấu đã đọc: ' + typeLabel(n)" [attr.data-testid]="'notif-read-' + n.id">
                  Đánh dấu đã đọc
                </button>
              }
            </p>
          </li>
        }
      </ul>
    }
  `,
})
export class NotificationListComponent implements OnInit {
  private readonly api = inject(NotificationApi);
  private readonly store = inject(NotificationStore);
  private readonly announcer = inject(Announcer);

  readonly list = signal<NotificationList>({ items: [], unreadCount: 0 });
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly actionError = signal<string | null>(null);
  readonly busyId = signal<string | null>(null);
  readonly unread = isUnread;
  readonly typeLabel = (n: AppNotification) => notificationTypeLabel(n.type);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.list().subscribe({
      next: (l) => {
        this.list.set(l);
        this.store.set(l.unreadCount);
        this.loading.set(false);
      },
      error: (e: ApiError) => {
        this.error.set(describeError(e));
        this.loading.set(false);
      },
    });
  }

  markRead(n: AppNotification): void {
    this.busyId.set(n.id);
    this.actionError.set(null);
    this.api.markRead(n.id).subscribe({
      next: (updated) => {
        const next = markReadLocally(this.list(), updated);
        this.list.set(next);
        this.store.set(next.unreadCount);
        this.busyId.set(null);
        this.announcer.announce('Đã đánh dấu đã đọc.');
      },
      error: (e: ApiError) => {
        this.actionError.set(describeError(e));
        this.busyId.set(null);
        this.announcer.announce(describeError(e), 'assertive');
      },
    });
  }
}
