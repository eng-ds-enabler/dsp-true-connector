import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { StatusListDetail } from '../../../models/status-list.model';
import { StatusListsService } from '../../../services/status-lists/status-lists.service';
import { SnackbarService } from '../../../services/snackbar/snackbar.service';
import {
  ConfirmationDialogComponent,
  ConfirmationDialogData,
} from '../../confirmation-dialog/confirmation-dialog.component';

@Component({
  selector: 'app-status-list-detail',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    FormsModule,
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatFormFieldModule,
    MatInputModule,
    MatDialogModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './status-list-detail.component.html',
  styleUrls: ['./status-list-detail.component.css'],
})
export class StatusListDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly statusListsService = inject(StatusListsService);
  private readonly dialog = inject(MatDialog);
  private readonly snackbar = inject(SnackbarService);

  listId = '';
  statusList: StatusListDetail | null = null;
  revokeIndexInput: number | null = null;
  revokeValidationError: string | null = null;
  isLoading = false;
  isRevoking = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.listId = this.route.snapshot.paramMap.get('listId') ?? '';
    this.loadStatusList();
  }

  loadStatusList(): void {
    if (!this.listId) {
      this.errorMessage = 'Missing status list ID.';
      return;
    }

    this.isLoading = true;
    this.errorMessage = null;

    this.statusListsService.getStatusList(this.listId).subscribe({
      next: (detail) => {
        this.statusList = detail;
        this.isLoading = false;
      },
      error: (err) => {
        this.errorMessage =
          err?.status === 404
            ? `Status list "${this.listId}" was not found.`
            : 'Failed to load status list details.';
        this.isLoading = false;
      },
    });
  }

  confirmRevoke(): void {
    this.revokeValidationError = null;
    if (!this.statusList) {
      return;
    }

    const index = this.revokeIndexInput;
    if (index === null || index === undefined || !Number.isInteger(index) || index < 0) {
      this.revokeValidationError = 'Enter a valid non-negative integer index.';
      return;
    }

    if (index >= this.statusList.allocatedCount) {
      this.revokeValidationError = `Index ${index} has not been allocated yet (allocated indices: 0 to ${Math.max(0, this.statusList.allocatedCount - 1)}).`;
      return;
    }

    const dialogRef = this.dialog.open<
      ConfirmationDialogComponent,
      ConfirmationDialogData,
      boolean
    >(ConfirmationDialogComponent, {
      data: {
        title: 'Revoke Credential Entry',
        message: `Permanently revoke entry #${index} in status list "${this.statusList.id}"? This action cannot be undone.`,
        confirmLabel: 'Revoke Entry',
        confirmColor: 'warn',
      },
    });

    dialogRef.afterClosed().subscribe((confirmed) => {
      if (!confirmed) {
        return;
      }
      this.revokeEntry(index);
    });
  }

  private revokeEntry(index: number): void {
    this.isRevoking = true;
    this.statusListsService.revokeEntry(this.listId, index).subscribe({
      next: (res) => {
        this.isRevoking = false;
        this.revokeIndexInput = null;
        const msg =
          res.status === 'ALREADY_REVOKED'
            ? `Entry #${index} was already revoked.`
            : `Entry #${index} revoked successfully.`;
        this.snackbar.showSuccess(msg);
        this.loadStatusList();
      },
      error: () => {
        this.isRevoking = false;
        this.snackbar.showError(`Failed to revoke entry #${index}.`);
      },
    });
  }
}
