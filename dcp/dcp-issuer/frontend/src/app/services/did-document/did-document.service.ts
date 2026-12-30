import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { DidDocument } from '../../models/did-document.model';

@Injectable({
  providedIn: 'root',
})
export class DidDocumentService {
  private readonly http = inject(HttpClient);

  getDidDocument(): Observable<DidDocument> {
    return this.http.get<DidDocument>('/.well-known/did.json');
  }
}
