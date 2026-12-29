import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { StatusListDetail, StatusListSummary } from '../../models/status-list.model';
import { ActionStatusResponse } from '../../models/credential-request.model';

@Injectable({
  providedIn: 'root',
})
export class StatusListsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/issuer/status-lists';

  listStatusLists(): Observable<StatusListSummary[]> {
    return this.http.get<StatusListSummary[]>(this.baseUrl);
  }

  getStatusList(listId: string): Observable<StatusListDetail> {
    return this.http.get<StatusListDetail>(`${this.baseUrl}/${encodeURIComponent(listId)}`);
  }

  revokeEntry(listId: string, index: number): Observable<ActionStatusResponse> {
    return this.http.post<ActionStatusResponse>(
      `${this.baseUrl}/${encodeURIComponent(listId)}/entries/${index}/revoke`,
      {}
    );
  }
}
