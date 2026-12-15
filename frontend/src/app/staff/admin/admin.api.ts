import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { RuntimeConfigService } from '../../core/config/runtime-config';
import {
  Account,
  AdminRole,
  CreateAccountRequest,
  FailedEvent,
  LoanOverview,
  PermissionLogEntry,
  ReplayLogEntry,
} from './admin.models';

@Injectable({ providedIn: 'root' })
export class AdminApi {
  private readonly http = inject(HttpClient);
  private readonly config = inject(RuntimeConfigService);

  private get base(): string {
    return this.config.value.api.admin + '/api/v1/admin';
  }

  createAccount(req: CreateAccountRequest): Observable<Account> {
    return this.http.post<Account>(`${this.base}/accounts`, req);
  }

  disable(subject: string): Observable<Account> {
    return this.http.post<Account>(`${this.base}/accounts/${encodeURIComponent(subject)}/disable`, {});
  }

  grant(subject: string, role: AdminRole): Observable<Account> {
    return this.http.post<Account>(`${this.base}/accounts/${encodeURIComponent(subject)}/roles`, { role });
  }

  revoke(subject: string, role: AdminRole): Observable<Account> {
    return this.http.delete<Account>(`${this.base}/accounts/${encodeURIComponent(subject)}/roles/${role}`);
  }

  loans(): Observable<LoanOverview[]> {
    return this.http.get<LoanOverview[]>(`${this.base}/loans`);
  }

  failedEvents(): Observable<FailedEvent[]> {
    return this.http.get<FailedEvent[]>(`${this.base}/failed-events`);
  }

  replay(id: number): Observable<ReplayLogEntry> {
    return this.http.post<ReplayLogEntry>(`${this.base}/failed-events/${id}/replay`, {});
  }

  permissionLog(): Observable<PermissionLogEntry[]> {
    return this.http.get<PermissionLogEntry[]>(`${this.base}/permission-log`);
  }

  replayLog(): Observable<ReplayLogEntry[]> {
    return this.http.get<ReplayLogEntry[]>(`${this.base}/replay-log`);
  }
}
