import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { SigningKey } from '../../models/signing-key.model';

@Injectable({
  providedIn: 'root',
})
export class KeysService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/issuer/key';

  listKeys(): Observable<SigningKey[]> {
    return this.http.get<SigningKey[]>(this.baseUrl);
  }

  rotateKey(): Observable<string> {
    return this.http.post(`${this.baseUrl}/rotate`, {}, { responseType: 'text' });
  }
}
