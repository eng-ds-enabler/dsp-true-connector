import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ActionStatusResponse,
  ApproveRequestPayload,
  CredentialRequest,
  CredentialRequestStatus,
  RejectRequestPayload,
} from '../../models/credential-request.model';

@Injectable({
  providedIn: 'root',
})
export class CredentialRequestsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/issuer/requests';

  listRequests(status?: CredentialRequestStatus | ''): Observable<CredentialRequest[]> {
    let params = new HttpParams();
    if (status) {
      params = params.set('status', status);
    }
    return this.http.get<CredentialRequest[]>(this.baseUrl, { params });
  }

  getRequest(requestId: string): Observable<CredentialRequest> {
    return this.http.get<CredentialRequest>(`${this.baseUrl}/${encodeURIComponent(requestId)}`);
  }

  approveRequest(
    requestId: string,
    payload?: ApproveRequestPayload
  ): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(
      `${this.baseUrl}/${encodeURIComponent(requestId)}/approve`,
      payload ?? {}
    );
  }

  rejectRequest(
    requestId: string,
    payload: RejectRequestPayload
  ): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(
      `${this.baseUrl}/${encodeURIComponent(requestId)}/reject`,
      payload
    );
  }
}
