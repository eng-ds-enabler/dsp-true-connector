import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CreateCredentialDefinitionPayload,
  CredentialDefinition,
  CredentialDefinitionStatus,
  CredentialOptionsResponse,
  DeleteCredentialDefinitionResponse,
  IssuedCredentialSummary,
  UpdateCredentialDefinitionPayload,
} from '../../models/credential-definition.model';

@Injectable({
  providedIn: 'root',
})
export class CredentialDefinitionsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/issuer/credentials';

  listDefinitions(status?: CredentialDefinitionStatus | ''): Observable<CredentialDefinition[]> {
    let params = new HttpParams();
    if (status) {
      params = params.set('status', status);
    }
    return this.http.get<CredentialDefinition[]>(this.baseUrl, { params });
  }

  getOptions(): Observable<CredentialOptionsResponse> {
    return this.http.get<CredentialOptionsResponse>(`${this.baseUrl}/options`);
  }

  getDefinition(id: string): Observable<CredentialDefinition> {
    return this.http.get<CredentialDefinition>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }

  listIssuedCredentials(id: string): Observable<IssuedCredentialSummary[]> {
    return this.http.get<IssuedCredentialSummary[]>(
      `${this.baseUrl}/${encodeURIComponent(id)}/issued`
    );
  }

  createDefinition(
    payload: CreateCredentialDefinitionPayload
  ): Observable<CredentialDefinition> {
    return this.http.post<CredentialDefinition>(this.baseUrl, payload);
  }

  updateDefinition(
    id: string,
    payload: UpdateCredentialDefinitionPayload
  ): Observable<CredentialDefinition> {
    return this.http.put<CredentialDefinition>(
      `${this.baseUrl}/${encodeURIComponent(id)}`,
      payload
    );
  }

  activateDefinition(id: string): Observable<CredentialDefinition> {
    return this.http.post<CredentialDefinition>(
      `${this.baseUrl}/${encodeURIComponent(id)}/activate`,
      {}
    );
  }

  deactivateDefinition(id: string): Observable<CredentialDefinition> {
    return this.http.post<CredentialDefinition>(
      `${this.baseUrl}/${encodeURIComponent(id)}/deactivate`,
      {}
    );
  }

  deleteOrRevokeDefinition(
    id: string
  ): Observable<DeleteCredentialDefinitionResponse | null> {
    return this.http.delete<DeleteCredentialDefinitionResponse | null>(
      `${this.baseUrl}/${encodeURIComponent(id)}`
    );
  }
}
