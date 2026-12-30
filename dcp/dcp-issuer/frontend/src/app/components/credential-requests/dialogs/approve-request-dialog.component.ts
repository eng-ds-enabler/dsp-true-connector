import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatChipsModule } from '@angular/material/chips';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { ApproveRequestPayload } from '../../../models/credential-request.model';
import { ClaimRule, CredentialDefinition } from '../../../models/credential-definition.model';
import { CredentialDefinitionsService } from '../../../services/credential-definitions/credential-definitions.service';

export interface ApproveDialogData {
  requestId: string;
  credentialIds?: string[];
}

interface DynamicClaimField {
  rule: ClaimRule;
  value: string;
}

interface FixedClaimDisplay {
  name: string;
  value: string;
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
    MatSelectModule,
    MatChipsModule,
    MatExpansionModule,
    MatProgressSpinnerModule,
  ],
  template: `
    <h2 mat-dialog-title>Approve Credential Request</h2>
    <mat-dialog-content class="dialog-content">
      <p>
        Approve request <strong>{{ data.requestId }}</strong> and issue &amp; deliver the requested
        Verifiable Credentials to the holder?
      </p>

      <div *ngIf="isLoadingSchema" class="loading-row">
        <mat-spinner diameter="24"></mat-spinner>
        <span>Loading credential claim rules...</span>
      </div>

      <div *ngIf="!isLoadingSchema && fixedDefaults.length > 0" class="fixed-claims" data-testid="approve-fixed-claims">
        <span class="section-label">Fixed Claims (non-overridable)</span>
        <mat-chip-set>
          <mat-chip *ngFor="let item of fixedDefaults">{{ item.name }}: {{ item.value }}</mat-chip>
        </mat-chip-set>
      </div>

      <div *ngIf="!isLoadingSchema && dynamicClaims.length > 0" class="dynamic-claims" data-testid="approve-dynamic-claims">
        <span class="section-label">Configured Claims</span>

        <ng-container *ngFor="let field of dynamicClaims">
          <mat-form-field
            *ngIf="field.rule.allowedValues.length > 0"
            appearance="outline"
            class="full-width"
          >
            <mat-label>{{ field.rule.name }}{{ field.rule.required ? ' *' : '' }}</mat-label>
            <mat-select
              [(ngModel)]="field.value"
              [attr.data-testid]="'approve-claim-select-' + field.rule.name"
            >
              <mat-option *ngIf="!field.rule.required" value="">(None)</mat-option>
              <mat-option *ngFor="let opt of field.rule.allowedValues" [value]="opt">
                {{ opt }}
              </mat-option>
            </mat-select>
          </mat-form-field>

          <mat-form-field
            *ngIf="field.rule.allowedValues.length === 0"
            appearance="outline"
            class="full-width"
          >
            <mat-label>{{ field.rule.name }}{{ field.rule.required ? ' *' : '' }}</mat-label>
            <input
              matInput
              [(ngModel)]="field.value"
              [placeholder]="field.rule.pattern ? 'Pattern: ' + field.rule.pattern : ''"
              [attr.data-testid]="'approve-claim-input-' + field.rule.name"
            />
          </mat-form-field>
        </ng-container>
      </div>

      <mat-expansion-panel class="extra-panel">
        <mat-expansion-panel-header>
          <mat-panel-title>Additional Custom Claims (JSON)</mat-panel-title>
        </mat-expansion-panel-header>
        <mat-form-field appearance="outline" class="full-width">
          <mat-label>Custom Claims (optional JSON object)</mat-label>
          <textarea
            matInput
            rows="3"
            [(ngModel)]="customClaimsJson"
            placeholder='{"country_code": "IT"}'
            data-testid="approve-custom-claims"
          ></textarea>
        </mat-form-field>
      </mat-expansion-panel>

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
        [disabled]="isLoadingSchema"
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
        min-width: 400px;
      }
      .full-width {
        width: 100%;
      }
      .loading-row {
        display: flex;
        align-items: center;
        gap: 8px;
        color: #5f6368;
      }
      .section-label {
        display: block;
        font-size: 12px;
        font-weight: 600;
        text-transform: uppercase;
        color: #5f6368;
        margin-bottom: 6px;
      }
      .dynamic-claims {
        display: flex;
        flex-direction: column;
        gap: 4px;
      }
      .extra-panel {
        box-shadow: none;
        border: 1px solid #e0e0e0;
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
export class ApproveRequestDialogComponent implements OnInit {
  readonly dialogRef = inject(MatDialogRef<ApproveRequestDialogComponent, ApproveRequestPayload>);
  readonly data = inject<ApproveDialogData>(MAT_DIALOG_DATA);
  private readonly definitionsService = inject(CredentialDefinitionsService);

  isLoadingSchema = false;
  fixedDefaults: FixedClaimDisplay[] = [];
  dynamicClaims: DynamicClaimField[] = [];
  customClaimsJson = '';
  validationError: string | null = null;

  ngOnInit(): void {
    const ids = this.data.credentialIds || [];
    if (ids.length === 0) {
      return;
    }

    this.isLoadingSchema = true;
    const calls = ids.map((id) =>
      this.definitionsService.getDefinition(id).pipe(catchError(() => of(null)))
    );

    forkJoin(calls).subscribe((definitions) => {
      this.buildSchemaFields(definitions.filter((d): d is CredentialDefinition => d !== null));
      this.isLoadingSchema = false;
    });
  }

  confirm(): void {
    this.validationError = null;
    const merged: Record<string, unknown> = {};

    for (const field of this.dynamicClaims) {
      const value = field.value.trim();
      if (field.rule.required && !value) {
        this.validationError = `Claim "${field.rule.name}" is required.`;
        return;
      }
      if (value) {
        if (
          field.rule.allowedValues.length > 0 &&
          !field.rule.allowedValues.includes(value)
        ) {
          this.validationError = `Claim "${field.rule.name}" must be one of: ${field.rule.allowedValues.join(', ')}.`;
          return;
        }
        if (field.rule.pattern) {
          const regex = new RegExp(field.rule.pattern);
          if (!regex.test(value)) {
            this.validationError = `Claim "${field.rule.name}" does not match pattern ${field.rule.pattern}.`;
            return;
          }
        }
        merged[field.rule.name] = value;
      }
    }

    const trimmedJson = this.customClaimsJson.trim();
    if (trimmedJson) {
      try {
        const parsed: unknown = JSON.parse(trimmedJson);
        if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
          this.validationError = 'Custom claims must be a valid JSON object.';
          return;
        }
        Object.assign(merged, parsed as Record<string, unknown>);
      } catch {
        this.validationError = 'Invalid JSON syntax in Custom Claims.';
        return;
      }
    }

    if (Object.keys(merged).length === 0) {
      this.dialogRef.close({});
      return;
    }
    this.dialogRef.close({ customClaims: merged });
  }

  private buildSchemaFields(definitions: CredentialDefinition[]): void {
    const seenDynamic = new Set<string>();
    const seenFixed = new Set<string>();

    for (const def of definitions) {
      const defaults = def.defaultClaims || {};
      for (const rule of def.claimRules || []) {
        const defaultVal = defaults[rule.name];
        const defaultStr =
          defaultVal !== undefined && defaultVal !== null ? String(defaultVal) : '';

        if (!rule.overridable && defaultStr !== '') {
          if (!seenFixed.has(rule.name)) {
            seenFixed.add(rule.name);
            this.fixedDefaults.push({ name: rule.name, value: defaultStr });
          }
        } else if (!seenDynamic.has(rule.name)) {
          seenDynamic.add(rule.name);
          this.dynamicClaims.push({ rule, value: defaultStr });
        }
      }
    }
  }
}
