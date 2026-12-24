import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { RuntimeConfigService } from '../../core/config/runtime-config';
import { Disbursement } from './disbursement.models';

@Injectable({ providedIn: 'root' })
export class DisbursementApi {
  private readonly http = inject(HttpClient);
  private readonly config = inject(RuntimeConfigService);

  forLoan(loanId: string): Observable<Disbursement> {
    return this.http.get<Disbursement>(this.config.value.api.disbursement + '/api/v1/disbursements', {
      params: new HttpParams().set('loanId', loanId),
    });
  }
}
