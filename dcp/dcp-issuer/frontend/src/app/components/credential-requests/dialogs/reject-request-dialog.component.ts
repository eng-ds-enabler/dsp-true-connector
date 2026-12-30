import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RejectRequestPayload } from '../../../models/credential-request.model';

export interface RejectDialogData {
  requestId: string;
}

@Component({
  selector: 'app-reject-request-dialog',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    MatDialogModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
  ],
  template: `
    <h2 mat-dialog-title>Reject Credential Request</h2>
    <mat-dialog-content class="dialog-content">
      <p>
        Provide a reason for rejecting request <strong>{{ data.requestId }}</strong>:
      </p>

      <mat-form-field appearance="outline" class="full-width">
        <mat-label>Rejection reason</mat-label>
        <textarea
          matInput
          rows="3"
          required
          [(ngModel)]="reason"
          placeholder="Explain why this credential request is rejected"
          data-testid="reject-reason-input"
        ></textarea>
      </mat-form-field>

      <div *ngIf="validationError" class="validation-error" role="alert" data-testid="reject-dialog-error">
        {{ validationError }}
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button type="button" (click)="dialogRef.close()">Cancel</button>
      <button
        mat-flat-button
        color="warn"
        type="button"
        data-testid="confirm-reject-btn"
        (click)="confirm()"
      >
        Reject Request
      </button>
    </mat-dialog-actions>
  `,
  styles: [
    `
      .dialog-content {
        display: flex;
        flex-direction: column;
        gap: 0.75rem;
        min-width: 360px;
      }
      .full-width {
        width: 100%;
      }
      .validation-error {
        color: #991b1b;
        background: #fef2f2;
        border: 1px solid #fecaca;
        border-radius: 6px;
        padding: 0.5rem 0.75rem;
        font-size: 0.85rem;
      }
    `,
  ],
})
export class RejectRequestDialogComponent {
  readonly dialogRef = inject(MatDialogRef<RejectRequestDialogComponent, RejectRequestPayload>);
  readonly data = inject<RejectDialogData>(MAT_DIALOG_DATA);

  reason = '';
  validationError: string | null = null;

  confirm(): void {
    const trimmed = this.reason.trim();
    if (!trimmed) {
      this.validationError = 'Rejection reason is required.';
      return;
    }
    this.dialogRef.close({ reason: trimmed });
  }
}
