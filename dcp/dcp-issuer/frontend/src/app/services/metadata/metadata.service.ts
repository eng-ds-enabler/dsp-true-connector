import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { HealthResponse, IssuerMetadata } from '../../models/issuer-metadata.model';

@Injectable({
  providedIn: 'root',
})
export class MetadataService {
  private readonly http = inject(HttpClient);

  getMetadata(): Observable<IssuerMetadata> {
    return this.http.get<IssuerMetadata>('/api/issuer/metadata');
  }

  getHealth(): Observable<HealthResponse> {
    return this.http.get<HealthResponse>('/actuator/health');
  }
}
