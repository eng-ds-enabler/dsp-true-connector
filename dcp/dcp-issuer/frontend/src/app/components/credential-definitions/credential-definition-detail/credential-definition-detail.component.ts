import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe, JsonPipe } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import {
  ClaimRule,
  CredentialDefinition,
  CredentialDefinitionStatus,
  IssuedCredentialSummary,
} from '../../../models/credential-definition.model';
import { CredentialDefinitionsService } from '../../../services/credential-definitions/credential-definitions.service';
import { StatusListsService } from '../../../services/status-lists/status-lists.service';
import { SnackbarService } from '../../../services/snackbar/snackbar.service';
import {
  ConfirmationDialogComponent,
  ConfirmationDialogData,
} from '../../confirmation-dialog/confirmation-dialog.component';

interface ClaimDisplayRow {
  name: string;
  defaultValue: string;
  required: boolean;
  overridable: boolean;
  allowedValues: string[];
  pattern: string;
}

@Component({
  selector: 'app-credential-definition-detail',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    JsonPipe,
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatTableModule,
    MatChipsModule,
    MatTooltipModule,
    MatDialogModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './credential-definition-detail.component.html',
  styleUrls: ['./credential-definition-detail.component.css'],
})
export class CredentialDefinitionDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly definitionsService = inject(CredentialDefinitionsService);
  private readonly statusListsService = inject(StatusListsService);
  private readonly snackbar = inject(SnackbarService);
  private readonly dialog = inject(MatDialog);

  readonly claimColumns = ['name', 'defaultValue', 'required', 'overridable', 'allowedValues', 'pattern'];
  readonly issuedColumns = [
    'holderDid',
    'requestId',
    'issuedClaims',
    'statusList',
    'issuedAt',
    'revoked',
    'actions',
  ];

  credentialId = '';
  definition: CredentialDefinition | null = null;
  claimRows: ClaimDisplayRow[] = [];
  issuedCredentials: IssuedCredentialSummary[] = [];
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.credentialId = this.route.snapshot.paramMap.get('credentialId') || '';
    if (this.credentialId) {
      this.loadDetails();
    }
  }

  loadDetails(): void {
    this.isLoading = true;
    this.errorMessage = null;

    forkJoin({
      definition: this.definitionsService.getDefinition(this.credentialId),
      issued: this.definitionsService.listIssuedCredentials(this.credentialId),
    }).subscribe({
      next: ({ definition, issued }) => {
        this.definition = definition;
        this.issuedCredentials = issued;
        this.claimRows = this.buildClaimRows(definition);
        this.isLoading = false;
      },
      error: (err) => {
        this.errorMessage = err?.error?.detail || 'Failed to load credential definition details.';
        this.isLoading = false;
      },
    });
  }

  toggleStatus(): void {
    if (!this.definition || this.definition.status === 'REVOKED') {
      return;
    }
    const def = this.definition;
    const action$ =
      def.status === 'ACTIVE'
        ? this.definitionsService.deactivateDefinition(def.id)
        : this.definitionsService.activateDefinition(def.id);
    const label = def.status === 'ACTIVE' ? 'deactivated' : 'activated';

    action$.subscribe({
      next: () => {
        this.snackbar.showSuccess(`Credential definition "${def.credentialType}" ${label}.`);
        this.loadDetails();
      },
      error: (err) => {
        this.snackbar.showError(err?.error?.detail || 'Failed to update status.');
      },
    });
  }

  confirmDeleteOrRevoke(): void {
    if (!this.definition) {
      return;
    }
    const def = this.definition;
    const isHardDelete = def.deleteAction === 'HARD_DELETE';
    const data: ConfirmationDialogData = isHardDelete
      ? {
          title: 'Delete Credential Definition',
          message: `Permanently delete draft credential definition "${def.credentialType}"?`,
          confirmLabel: 'Delete',
          confirmColor: 'warn',
        }
      : {
          title: 'Revoke Credential Definition',
          message: `Revoke "${def.credentialType}"? This will remove it from Issuer Metadata and permanently revoke ${def.activeIssuedCount} active issued credential(s) in Status Lists.`,
          confirmLabel: 'Revoke & Retire',
          confirmColor: 'warn',
        };

    this.dialog
      .open(ConfirmationDialogComponent, { width: '460px', data })
      .afterClosed()
      .subscribe((confirmed) => {
        if (!confirmed) {
          return;
        }
        this.definitionsService.deleteOrRevokeDefinition(def.id).subscribe({
          next: (res) => {
            if (res && res.action === 'REVOKED') {
              this.snackbar.showSuccess(
                `Revoked "${def.credentialType}" and ${res.revokedCount} issued credential(s).`
              );
              this.loadDetails();
            } else {
              this.snackbar.showSuccess(`Deleted credential definition "${def.credentialType}".`);
              this.router.navigate(['/credentials']);
            }
          },
          error: (err) => {
            this.snackbar.showError(err?.error?.detail || 'Failed to delete/revoke credential definition.');
          },
        });
      });
  }

  revokeSingleIssued(record: IssuedCredentialSummary): void {
    if (record.revoked || !record.statusListId || record.statusListIndex === null || record.statusListIndex === undefined) {
      return;
    }
    const data: ConfirmationDialogData = {
      title: 'Revoke Issued Credential',
      message: `Permanently revoke credential issued to ${record.holderDid} (status list index ${record.statusListIndex})?`,
      confirmLabel: 'Revoke',
      confirmColor: 'warn',
    };
    this.dialog
      .open(ConfirmationDialogComponent, { width: '440px', data })
      .afterClosed()
      .subscribe((confirmed) => {
        if (!confirmed || !record.statusListId || record.statusListIndex === null || record.statusListIndex === undefined) {
          return;
        }
        this.statusListsService.revokeEntry(record.statusListId, record.statusListIndex).subscribe({
          next: () => {
            this.snackbar.showSuccess('Issued credential revoked.');
            this.loadDetails();
          },
          error: () => {
            this.snackbar.showError('Failed to revoke issued credential.');
          },
        });
      });
  }

  formatClaims(claims: Record<string, unknown> | null | undefined): string {
    if (!claims || Object.keys(claims).length === 0) {
      return '—';
    }
    return Object.entries(claims)
      .map(([k, v]) => `${k}=${String(v)}`)
      .join(', ');
  }

  statusClass(status: CredentialDefinitionStatus): string {
    switch (status) {
      case 'ACTIVE':
        return 'status-active';
      case 'REVOKED':
        return 'status-revoked';
      default:
        return 'status-draft';
    }
  }

  private buildClaimRows(def: CredentialDefinition): ClaimDisplayRow[] {
    const defaults = def.defaultClaims || {};
    const rulesByName = new Map<string, ClaimRule>();
    for (const rule of def.claimRules || []) {
      rulesByName.set(rule.name, rule);
    }
    const allNames = new Set<string>([...Object.keys(defaults), ...rulesByName.keys()]);
    return Array.from(allNames).map((name) => {
      const rule = rulesByName.get(name);
      const val = defaults[name];
      return {
        name,
        defaultValue: val !== undefined && val !== null ? String(val) : '—',
        required: rule ? rule.required : false,
        overridable: rule ? rule.overridable : true,
        allowedValues: rule?.allowedValues || [],
        pattern: rule?.pattern || '—',
      };
    });
  }
}

