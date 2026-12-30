import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import {
  ApproveRequestPayload,
  CredentialRequest,
  CredentialRequestStatus,
  RejectRequestPayload,
} from '../../../models/credential-request.model';
import { CredentialRequestsService } from '../../../services/credential-requests/credential-requests.service';
import { SnackbarService } from '../../../services/snackbar/snackbar.service';
import { ApproveRequestDialogComponent } from '../dialogs/approve-request-dialog.component';
import { RejectRequestDialogComponent } from '../dialogs/reject-request-dialog.component';

@Component({
  selector: 'app-credential-request-detail',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatDialogModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './credential-request-detail.component.html',
  styleUrls: ['./credential-request-detail.component.css'],
})
export class CredentialRequestDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly requestsService = inject(CredentialRequestsService);
  private readonly dialog = inject(MatDialog);
  private readonly snackbar = inject(SnackbarService);

  requestId = '';
  request: CredentialRequest | null = null;
  isLoading = false;
  isProcessing = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.requestId = this.route.snapshot.paramMap.get('requestId') ?? '';
    this.loadRequest();
  }

  get canTakeAction(): boolean {
    return (
      this.request !== null &&
      (this.request.status === 'RECEIVED' || this.request.status === 'PENDING')
    );
  }

  loadRequest(): void {
    if (!this.requestId) {
      this.errorMessage = 'Missing credential request ID.';
      return;
    }

    this.isLoading = true;
    this.errorMessage = null;

    this.requestsService.getRequest(this.requestId).subscribe({
      next: (item) => {
        this.request = item;
        this.isLoading = false;
      },
      error: (err) => {
        this.errorMessage =
          err?.status === 404
            ? `Credential request "${this.requestId}" was not found.`
            : 'Failed to load credential request details.';
        this.isLoading = false;
      },
    });
  }

  openApproveDialog(): void {
    if (!this.request) {
      return;
    }

    const dialogRef = this.dialog.open<
      ApproveRequestDialogComponent,
      { requestId: string; credentialIds: string[] },
      ApproveRequestPayload
    >(ApproveRequestDialogComponent, {
      data: {
        requestId: this.request.issuerPid,
        credentialIds: this.request.credentialIds || [],
      },
      width: '540px',
    });

    dialogRef.afterClosed().subscribe((payload) => {
      if (payload === undefined) {
        return;
      }
      this.submitApproval(payload);
    });
  }

  openRejectDialog(): void {
    if (!this.request) {
      return;
    }

    const dialogRef = this.dialog.open<
      RejectRequestDialogComponent,
      { requestId: string },
      RejectRequestPayload
    >(RejectRequestDialogComponent, {
      data: { requestId: this.request.issuerPid },
    });

    dialogRef.afterClosed().subscribe((payload) => {
      if (!payload) {
        return;
      }
      this.submitRejection(payload);
    });
  }

  statusClass(status: CredentialRequestStatus | null): string {
    return status ? `status-${status.toLowerCase()}` : '';
  }

  private submitApproval(payload: ApproveRequestPayload): void {
    this.isProcessing = true;
    this.requestsService.approveRequest(this.requestId, payload).subscribe({
      next: () => {
        this.isProcessing = false;
        this.snackbar.showSuccess('Credential request approved and credentials issued.');
        this.loadRequest();
      },
      error: () => {
        this.isProcessing = false;
        this.snackbar.showError('Failed to approve credential request.');
        this.loadRequest();
      },
    });
  }

  private submitRejection(payload: RejectRequestPayload): void {
    this.isProcessing = true;
    this.requestsService.rejectRequest(this.requestId, payload).subscribe({
      next: () => {
        this.isProcessing = false;
        this.snackbar.showSuccess('Credential request rejected.');
        this.loadRequest();
      },
      error: () => {
        this.isProcessing = false;
        this.snackbar.showError('Failed to reject credential request.');
      },
    });
  }
}
