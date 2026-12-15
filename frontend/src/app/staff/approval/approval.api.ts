import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { RuntimeConfigService } from '../../core/config/runtime-config';
import { Decision, DecisionRequest, QueueEntry } from './approval.models';

@Injectable({ providedIn: 'root' })
export class ApprovalApi {
  private readonly http = inject(HttpClient);
  private readonly config = inject(RuntimeConfigService);

  private get base(): string {
    return this.config.value.api.approval + '/api/v1/approvals';
  }

  queue(): Observable<QueueEntry[]> {
    return this.http.get<QueueEntry[]>(`${this.base}/queue`);
  }

  decide(loanId: string, req: DecisionRequest): Observable<Decision> {
    return this.http.post<Decision>(`${this.base}/${encodeURIComponent(loanId)}/decision`, req);
  }
}
