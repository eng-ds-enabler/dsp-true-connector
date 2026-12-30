import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ApproveRequestPayload } from '../../../models/credential-request.model';

export interface ApproveDialogData {
  requestId: string;
}

@Component({
  selector: 'app-approve-request-dialog',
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
    <h2 mat-dialog-title>Approve Credential Request</h2>
    <mat-dialog-content class="dialog-content">
      <p>
        Approve request <strong>{{ data.requestId }}</strong> and issue &amp; deliver the requested
        Verifiable Credentials to the holder?
      </p>

      <mat-form-field appearance="outline" class="full-width">
        <mat-label>Custom Claims (optional JSON object)</mat-label>
        <textarea
          matInput
          rows="4"
          [(ngModel)]="customClaimsJson"
          placeholder='{"country_code": "IT"}'
          data-testid="approve-custom-claims"
        ></textarea>
      </mat-form-field>

      <div *ngIf="validationError" class="validation-error" role="alert" data-testid="approve-dialog-error">
        {{ validationError }}
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button type="button" (click)="dialogRef.close()">Cancel</button>
      <button
        mat-flat-button
        color="primary"
        type="button"
        data-testid="confirm-approve-btn"
        (click)="confirm()"
      >
        Approve &amp; Issue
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
export class ApproveRequestDialogComponent {
  readonly dialogRef = inject(MatDialogRef<ApproveRequestDialogComponent, ApproveRequestPayload>);
  readonly data = inject<ApproveDialogData>(MAT_DIALOG_DATA);

  customClaimsJson = '';
  validationError: string | null = null;

  confirm(): void {
    this.validationError = null;
    const trimmed = this.customClaimsJson.trim();
    if (!trimmed) {
      this.dialogRef.close({});
      return;
    }

    try {
      const parsed: unknown = JSON.parse(trimmed);
      if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
        this.validationError = 'Custom claims must be a valid JSON object.';
        return;
      }
      this.dialogRef.close({ customClaims: parsed as Record<string, unknown> });
    } catch {
      this.validationError = 'Invalid JSON syntax in Custom Claims.';
    }
  }
}
