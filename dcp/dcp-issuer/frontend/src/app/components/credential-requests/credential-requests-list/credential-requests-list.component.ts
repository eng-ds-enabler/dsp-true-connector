import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { MatTableModule } from '@angular/material/table';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import {
  CredentialRequest,
  CredentialRequestStatus,
} from '../../../models/credential-request.model';
import { CredentialRequestsService } from '../../../services/credential-requests/credential-requests.service';

@Component({
  selector: 'app-credential-requests-list',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    DatePipe,
    MatTableModule,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatFormFieldModule,
    MatSelectModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './credential-requests-list.component.html',
  styleUrls: ['./credential-requests-list.component.css'],
})
export class CredentialRequestsListComponent implements OnInit {
  private readonly requestsService = inject(CredentialRequestsService);
  private readonly router = inject(Router);

  readonly displayedColumns = [
    'issuerPid',
    'holderDid',
    'credentialIds',
    'status',
    'createdAt',
    'actions',
  ];

  readonly statusOptions: Array<{ value: CredentialRequestStatus | ''; label: string }> = [
    { value: '', label: 'All statuses' },
    { value: 'RECEIVED', label: 'Received' },
    { value: 'PENDING', label: 'Pending' },
    { value: 'ISSUED', label: 'Issued' },
    { value: 'REJECTED', label: 'Rejected' },
  ];

  selectedStatus: CredentialRequestStatus | '' = '';
  requests: CredentialRequest[] = [];
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadRequests();
  }

  loadRequests(): void {
    this.isLoading = true;
    this.errorMessage = null;

    this.requestsService.listRequests(this.selectedStatus).subscribe({
      next: (items) => {
        this.requests = items;
        this.isLoading = false;
      },
      error: () => {
        this.errorMessage = 'Failed to load credential requests. Please try again.';
        this.isLoading = false;
      },
    });
  }

  onStatusChange(): void {
    this.loadRequests();
  }

  viewDetails(request: CredentialRequest): void {
    this.router.navigate(['/requests', request.issuerPid]);
  }

  statusClass(status: CredentialRequestStatus | null): string {
    return status ? `status-${status.toLowerCase()}` : '';
  }
}
