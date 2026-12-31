import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import {
  AbstractControl,
  FormArray,
  FormBuilder,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatChipsModule } from '@angular/material/chips';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import {
  ClaimRule,
  CreateCredentialDefinitionPayload,
  CredentialDefinition,
  CredentialOptionsResponse,
  UpdateCredentialDefinitionPayload,
} from '../../../models/credential-definition.model';
import { CredentialDefinitionsService } from '../../../services/credential-definitions/credential-definitions.service';
import { SnackbarService } from '../../../services/snackbar/snackbar.service';

@Component({
  selector: 'app-credential-definition-form',
  standalone: true,
  imports: [
    CommonModule,
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatCheckboxModule,
    MatChipsModule,
    MatExpansionModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './credential-definition-form.component.html',
  styleUrls: ['./credential-definition-form.component.css'],
})
export class CredentialDefinitionFormComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly definitionsService = inject(CredentialDefinitionsService);
  private readonly snackbar = inject(SnackbarService);

  isEditMode = false;
  credentialId: string | null = null;
  isLoading = false;
  isSubmitting = false;
  readOnlyReason: string | null = null;
  serverError: string | null = null;
  fieldErrors: Record<string, string> = {};

  options: CredentialOptionsResponse = {
    profiles: ['vc20-bssl/jwt', 'vc11-sl2021/jwt'],
    defaultProfile: 'vc20-bssl/jwt',
    bindingMethods: ['did:web', 'did:key'],
  };

  form: FormGroup = this.fb.group({
    id: [''],
    credentialType: ['', [Validators.required]],
    credentialSchema: ['', [Validators.required]],
    offerReason: ['issuance', [Validators.required]],
    profile: ['vc20-bssl/jwt', [Validators.required]],
    bindingMethods: [['did:web'], [Validators.required]],
    issuancePolicyJson: ['', [this.jsonObjectValidator()]],
    claimRows: this.fb.array([], [this.uniqueClaimNamesValidator()]),
  });

  ngOnInit(): void {
    this.credentialId = this.route.snapshot.paramMap.get('credentialId');
    this.isEditMode = !!this.credentialId;
    this.loadInitialData();
  }

  get claimRows(): FormArray<FormGroup> {
    return this.form.get('claimRows') as FormArray<FormGroup>;
  }

  get fieldErrorEntries(): Array<[string, string]> {
    return Object.entries(this.fieldErrors);
  }

  addClaimRow(
    name = '',
    defaultValue = '',
    required = false,
    overridable = true,
    allowedValues: string[] = [],
    pattern = ''
  ): void {
    const row = this.fb.group({
      name: [name, [Validators.required, this.reservedIdValidator()]],
      defaultValue: [defaultValue],
      required: [required],
      overridable: [overridable],
      allowedValues: [allowedValues],
      newAllowedValue: [''],
      pattern: [pattern],
    });
    this.claimRows.push(row);
    this.claimRows.updateValueAndValidity();
  }

  removeClaimRow(index: number): void {
    this.claimRows.removeAt(index);
    this.claimRows.updateValueAndValidity();
  }

  addAllowedValue(rowIndex: number, event?: Event): void {
    if (event) {
      event.preventDefault();
    }
    const row = this.claimRows.at(rowIndex);
    const raw = String(row.get('newAllowedValue')?.value || '').trim();
    if (!raw) {
      return;
    }
    const existing: string[] = [...(row.get('allowedValues')?.value || [])];
    const parts = raw
      .split(',')
      .map((p) => p.trim())
      .filter((p) => p.length > 0 && !existing.includes(p));
    if (parts.length > 0) {
      row.get('allowedValues')?.setValue([...existing, ...parts]);
    }
    row.get('newAllowedValue')?.setValue('');
  }

  removeAllowedValue(rowIndex: number, value: string): void {
    const row = this.claimRows.at(rowIndex);
    const existing: string[] = row.get('allowedValues')?.value || [];
    row.get('allowedValues')?.setValue(existing.filter((v) => v !== value));
  }

  onSubmit(): void {
    if (this.readOnlyReason || this.form.invalid || this.isSubmitting) {
      this.form.markAllAsTouched();
      return;
    }

    this.serverError = null;
    this.fieldErrors = {};
    this.isSubmitting = true;

    const { defaultClaims, claimRules } = this.extractClaimsPayload();
    const issuancePolicy = this.parseIssuancePolicy();
    const raw = this.form.getRawValue();

    if (this.isEditMode && this.credentialId) {
      const payload: UpdateCredentialDefinitionPayload = {
        credentialType: raw.credentialType.trim(),
        credentialSchema: raw.credentialSchema.trim(),
        offerReason: raw.offerReason.trim(),
        bindingMethods: raw.bindingMethods,
        profile: raw.profile,
        issuancePolicy,
        defaultClaims,
        claimRules,
      };
      this.definitionsService.updateDefinition(this.credentialId, payload).subscribe({
        next: (updated) => {
          this.isSubmitting = false;
          this.snackbar.showSuccess(`Updated credential definition "${updated.credentialType}".`);
          this.router.navigate(['/credentials', updated.id]);
        },
        error: (err) => this.handleServerError(err),
      });
    } else {
      const explicitId = String(raw.id || '').trim();
      const payload: CreateCredentialDefinitionPayload = {
        id: explicitId ? explicitId : null,
        credentialType: raw.credentialType.trim(),
        credentialSchema: raw.credentialSchema.trim(),
        offerReason: raw.offerReason.trim(),
        bindingMethods: raw.bindingMethods,
        profile: raw.profile,
        issuancePolicy,
        defaultClaims,
        claimRules,
      };
      this.definitionsService.createDefinition(payload).subscribe({
        next: (created) => {
          this.isSubmitting = false;
          this.snackbar.showSuccess(`Created draft credential definition "${created.credentialType}".`);
          this.router.navigate(['/credentials']);
        },
        error: (err) => this.handleServerError(err),
      });
    }
  }

  private loadInitialData(): void {
    this.isLoading = true;
    const def$ =
      this.isEditMode && this.credentialId
        ? this.definitionsService.getDefinition(this.credentialId)
        : of(null);

    forkJoin({
      options: this.definitionsService.getOptions(),
      definition: def$,
    }).subscribe({
      next: ({ options, definition }) => {
        this.options = options;
        if (definition) {
          this.populateForm(definition);
        } else {
          this.form.patchValue({
            profile: options.defaultProfile || options.profiles[0],
            bindingMethods: [options.bindingMethods[0] || 'did:web'],
          });
        }
        this.isLoading = false;
      },
      error: (err) => {
        this.serverError = err?.error?.detail || 'Failed to load credential definition form data.';
        this.isLoading = false;
      },
    });
  }

  private populateForm(def: CredentialDefinition): void {
    this.form.patchValue({
      id: def.id,
      credentialType: def.credentialType,
      credentialSchema: def.credentialSchema,
      offerReason: def.offerReason,
      profile: def.profile,
      bindingMethods: def.bindingMethods?.length ? def.bindingMethods : ['did:web'],
      issuancePolicyJson: def.issuancePolicy ? JSON.stringify(def.issuancePolicy, null, 2) : '',
    });
    this.form.get('id')?.disable();

    const defaults = def.defaultClaims || {};
    const rulesByName = new Map<string, ClaimRule>();
    for (const rule of def.claimRules || []) {
      rulesByName.set(rule.name, rule);
    }

    const allNames = new Set<string>([...Object.keys(defaults), ...rulesByName.keys()]);
    for (const name of allNames) {
      const rule = rulesByName.get(name);
      const defaultVal = defaults[name] !== undefined && defaults[name] !== null ? String(defaults[name]) : '';
      this.addClaimRow(
        name,
        defaultVal,
        rule ? rule.required : false,
        rule ? rule.overridable : true,
        rule ? [...(rule.allowedValues || [])] : [],
        rule?.pattern || ''
      );
    }

    if (!def.editable) {
      this.readOnlyReason = def.nonEditableReason || 'This credential definition cannot be edited.';
      this.form.disable();
    }
  }

  private extractClaimsPayload(): {
    defaultClaims: Record<string, unknown>;
    claimRules: ClaimRule[];
  } {
    const defaultClaims: Record<string, unknown> = {};
    const claimRules: ClaimRule[] = [];

    for (const row of this.claimRows.controls) {
      const name = String(row.get('name')?.value || '').trim();
      const defaultValue = String(row.get('defaultValue')?.value || '').trim();
      const required = !!row.get('required')?.value;
      const overridable = !!row.get('overridable')?.value;
      const allowedValues: string[] = [...(row.get('allowedValues')?.value || [])];
      const pattern = String(row.get('pattern')?.value || '').trim();

      if (defaultValue !== '') {
        defaultClaims[name] = defaultValue;
      }
      claimRules.push({
        name,
        required,
        overridable,
        allowedValues,
        pattern: pattern || null,
      });
    }
    return { defaultClaims, claimRules };
  }

  private parseIssuancePolicy(): Record<string, unknown> | null {
    const text = String(this.form.get('issuancePolicyJson')?.value || '').trim();
    if (!text) {
      return null;
    }
    return JSON.parse(text) as Record<string, unknown>;
  }

  private handleServerError(err: { error?: { detail?: string; message?: string; fieldErrors?: Record<string, string> } }): void {
    this.isSubmitting = false;
    this.serverError = err?.error?.detail || err?.error?.message || 'Failed to save credential definition.';
    this.fieldErrors = err?.error?.fieldErrors || {};
    this.snackbar.showError(this.serverError);
  }

  private reservedIdValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const value = String(control.value || '').trim();
      return value === 'id' ? { reservedId: true } : null;
    };
  }

  private uniqueClaimNamesValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const arr = control as FormArray;
      const seen = new Set<string>();
      for (const group of arr.controls) {
        const name = String(group.get('name')?.value || '').trim();
        if (!name) {
          continue;
        }
        if (seen.has(name)) {
          return { duplicateClaimName: name };
        }
        seen.add(name);
      }
      return null;
    };
  }

  private jsonObjectValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const text = String(control.value || '').trim();
      if (!text) {
        return null;
      }
      try {
        const parsed = JSON.parse(text);
        if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
          return { invalidJsonObject: true };
        }
        return null;
      } catch {
        return { invalidJson: true };
      }
    };
  }
}

