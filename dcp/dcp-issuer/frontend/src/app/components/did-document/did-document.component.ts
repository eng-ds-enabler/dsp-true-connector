import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { DidDocument, DidServiceEntry, VerificationMethod } from '../../models/did-document.model';
import { DidDocumentService } from '../../services/did-document/did-document.service';
import { SnackbarService } from '../../services/snackbar/snackbar.service';

@Component({
  selector: 'app-did-document',
  standalone: true,
  imports: [
    CommonModule,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatTableModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './did-document.component.html',
  styleUrls: ['./did-document.component.css'],
})
export class DidDocumentComponent implements OnInit {
  private readonly didService = inject(DidDocumentService);
  private readonly snackbar = inject(SnackbarService);

  readonly vmColumns = ['id', 'type', 'keyInfo'];
  readonly serviceColumns = ['id', 'type', 'endpoint'];

  didDocument: DidDocument | null = null;
  formattedJson = '';
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadDidDocument();
  }

  loadDidDocument(): void {
    this.isLoading = true;
    this.errorMessage = null;

    this.didService.getDidDocument().subscribe({
      next: (doc) => {
        this.didDocument = doc;
        this.formattedJson = JSON.stringify(doc, null, 2);
        this.isLoading = false;
      },
      error: () => {
        this.errorMessage = 'Failed to load Issuer DID document from /.well-known/did.json.';
        this.isLoading = false;
      },
    });
  }

  copyJson(): void {
    if (!this.formattedJson) {
      return;
    }
    navigator.clipboard?.writeText(this.formattedJson).then(
      () => this.snackbar.showSuccess('DID document copied to clipboard.'),
      () => this.snackbar.showError('Unable to copy DID document to clipboard.')
    );
  }

  keySummary(vm: VerificationMethod): string {
    const jwk = vm.publicKeyJwk;
    if (!jwk) {
      return '—';
    }
    const kty = jwk['kty'] ?? '';
    const crv = jwk['crv'] ?? '';
    return [kty, crv].filter(Boolean).join(' / ') || 'JWK';
  }

  formatEndpoint(service: DidServiceEntry): string {
    if (typeof service.serviceEndpoint === 'string') {
      return service.serviceEndpoint;
    }
    return JSON.stringify(service.serviceEndpoint);
  }
}
