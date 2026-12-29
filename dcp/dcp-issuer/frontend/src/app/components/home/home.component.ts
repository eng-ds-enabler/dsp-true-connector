import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { CredentialRequestsService } from '../../services/credential-requests/credential-requests.service';
import { StatusListsService } from '../../services/status-lists/status-lists.service';
import { KeysService } from '../../services/keys/keys.service';
import { MetadataService } from '../../services/metadata/metadata.service';
import { CredentialObject } from '../../models/issuer-metadata.model';

@Component({
  selector: 'app-home',
  standalone: true,
  imports: [
    CommonModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatTableModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './home.component.html',
  styleUrls: ['./home.component.css'],
})
export class HomeComponent implements OnInit {
  private readonly requestsService = inject(CredentialRequestsService);
  private readonly statusListsService = inject(StatusListsService);
  private readonly keysService = inject(KeysService);
  private readonly metadataService = inject(MetadataService);

  readonly credentialColumns = ['credentialType', 'profile', 'id', 'offerReason'];

  isLoading = false;
  pendingCount = 0;
  issuedCount = 0;
  rejectedCount = 0;
  revokedCount = 0;
  activeKeyAlias = '—';
  healthStatus = 'UNKNOWN';
  issuerDid = '—';
  supportedCredentials: CredentialObject[] = [];

  ngOnInit(): void {
    this.loadDashboard();
  }

  loadDashboard(): void {
    this.isLoading = true;

    forkJoin({
      requests: this.requestsService.listRequests().pipe(catchError(() => of([]))),
      statusLists: this.statusListsService.listStatusLists().pipe(catchError(() => of([]))),
      keys: this.keysService.listKeys().pipe(catchError(() => of([]))),
      metadata: this.metadataService.getMetadata().pipe(catchError(() => of(null))),
      health: this.metadataService.getHealth().pipe(catchError(() => of({ status: 'DOWN' }))),
    }).subscribe(({ requests, statusLists, keys, metadata, health }) => {
      this.pendingCount = requests.filter(
        (r) => r.status === 'RECEIVED' || r.status === 'PENDING'
      ).length;
      this.issuedCount = requests.filter((r) => r.status === 'ISSUED').length;
      this.rejectedCount = requests.filter((r) => r.status === 'REJECTED').length;
      this.revokedCount = statusLists.reduce((sum, list) => sum + list.revokedCount, 0);

      const activeKey = keys.find((k) => k.active);
      this.activeKeyAlias = activeKey ? activeKey.alias : '—';
      this.healthStatus = health.status || 'UNKNOWN';
      this.issuerDid = metadata?.issuer || '—';
      this.supportedCredentials = metadata?.credentialsSupported || [];
      this.isLoading = false;
    });
  }
}
