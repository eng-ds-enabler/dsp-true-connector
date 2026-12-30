import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { MatCardModule } from '@angular/material/card';
import { MatTableModule } from '@angular/material/table';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { SigningKey } from '../../models/signing-key.model';
import { KeysService } from '../../services/keys/keys.service';
import { SnackbarService } from '../../services/snackbar/snackbar.service';
import {
  ConfirmationDialogComponent,
  ConfirmationDialogData,
} from '../confirmation-dialog/confirmation-dialog.component';

@Component({
  selector: 'app-key-management',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    MatCardModule,
    MatTableModule,
    MatButtonModule,
    MatIconModule,
    MatDialogModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './key-management.component.html',
  styleUrls: ['./key-management.component.css'],
})
export class KeyManagementComponent implements OnInit {
  private readonly keysService = inject(KeysService);
  private readonly dialog = inject(MatDialog);
  private readonly snackbar = inject(SnackbarService);

  readonly displayedColumns = ['alias', 'status', 'createdAt', 'archivedAt'];

  keys: SigningKey[] = [];
  isLoading = false;
  isRotating = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadKeys();
  }

  loadKeys(): void {
    this.isLoading = true;
    this.errorMessage = null;

    this.keysService.listKeys().subscribe({
      next: (items) => {
        this.keys = items;
        this.isLoading = false;
      },
      error: () => {
        this.errorMessage = 'Failed to load signing keys. Please try again.';
        this.isLoading = false;
      },
    });
  }

  confirmRotateKey(): void {
    const dialogRef = this.dialog.open<
      ConfirmationDialogComponent,
      ConfirmationDialogData,
      boolean
    >(ConfirmationDialogComponent, {
      data: {
        title: 'Rotate Signing Key',
        message:
          'Generate a new ECDSA signing key and promote it as the active Issuer signing key? The previous key will be archived and retained in the DID document during the grace period.',
        confirmLabel: 'Rotate Key',
        confirmColor: 'primary',
      },
    });

    dialogRef.afterClosed().subscribe((confirmed) => {
      if (!confirmed) {
        return;
      }
      this.rotateKey();
    });
  }

  private rotateKey(): void {
    this.isRotating = true;
    this.keysService.rotateKey().subscribe({
      next: (message) => {
        this.isRotating = false;
        this.snackbar.showSuccess(message || 'Signing key rotated successfully.');
        this.loadKeys();
      },
      error: () => {
        this.isRotating = false;
        this.snackbar.showError('Failed to rotate signing key.');
      },
    });
  }
}
