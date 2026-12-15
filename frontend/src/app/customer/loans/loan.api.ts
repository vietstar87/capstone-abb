import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { RuntimeConfigService } from '../../core/config/runtime-config';
import { Loan, SubmitLoanRequest } from './loan.models';

@Injectable({ providedIn: 'root' })
export class LoanApi {
  private readonly http = inject(HttpClient);
  private readonly config = inject(RuntimeConfigService);

  private get base(): string {
    return this.config.value.api.loan + '/api/v1/loans';
  }

  submit(request: SubmitLoanRequest, idempotencyKey: string): Observable<Loan> {
    return this.http.post<Loan>(this.base, request, {
      headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }),
    });
  }

  list(): Observable<Loan[]> {
    return this.http.get<Loan[]>(this.base);
  }

  get(id: string): Observable<Loan> {
    return this.http.get<Loan>(`${this.base}/${encodeURIComponent(id)}`);
  }

  cancel(id: string): Observable<Loan> {
    return this.http.post<Loan>(`${this.base}/${encodeURIComponent(id)}/cancel`, {});
  }
}
