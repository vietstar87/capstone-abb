import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { RuntimeConfigService } from '../../core/config/runtime-config';
import { AppNotification, NotificationList } from './notification.models';

@Injectable({ providedIn: 'root' })
export class NotificationApi {
  private readonly http = inject(HttpClient);
  private readonly config = inject(RuntimeConfigService);

  private get base(): string {
    return this.config.value.api.notification + '/api/v1/notifications';
  }

  list(): Observable<NotificationList> {
    return this.http.get<NotificationList>(this.base);
  }

  markRead(id: string): Observable<AppNotification> {
    return this.http.post<AppNotification>(`${this.base}/${encodeURIComponent(id)}/read`, {});
  }
}
