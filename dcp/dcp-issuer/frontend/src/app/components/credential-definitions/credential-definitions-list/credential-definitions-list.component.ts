import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MatTableModule } from '@angular/material/table';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { MatInputModule } from '@angular/material/input';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import {
  CredentialDefinition,
  CredentialDefinitionStatus,
} from '../../../models/credential-definition.model';
import { CredentialDefinitionsService } from '../../../services/credential-definitions/credential-definitions.service';
import { SnackbarService } from '../../../services/snackbar/snackbar.service';
import {
  ConfirmationDialogComponent,
  ConfirmationDialogData,
} from '../../confirmation-dialog/confirmation-dialog.component';

@Component({
  selector: 'app-credential-definitions-list',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    MatTableModule,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatFormFieldModule,
    MatSelectModule,
    MatInputModule,
    MatTooltipModule,
    MatDialogModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './credential-definitions-list.component.html',
  styleUrls: ['./credential-definitions-list.component.css'],
})
export class CredentialDefinitionsListComponent implements OnInit {
  private readonly definitionsService = inject(CredentialDefinitionsService);
  private readonly snackbar = inject(SnackbarService);
  private readonly dialog = inject(MatDialog);
  private readonly router = inject(Router);

  readonly displayedColumns = ['credentialType', 'profile', 'status', 'claims', 'issued', 'actions'];

  readonly statusOptions: Array<{ value: CredentialDefinitionStatus | ''; label: string }> = [
    { value: '', label: 'All statuses' },
    { value: 'DRAFT', label: 'Draft' },
    { value: 'ACTIVE', label: 'Active' },
    { value: 'REVOKED', label: 'Revoked' },
  ];

  selectedStatus: CredentialDefinitionStatus | '' = '';
  searchTerm = '';
  definitions: CredentialDefinition[] = [];
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadDefinitions();
  }

  get filteredDefinitions(): CredentialDefinition[] {
    const query = this.searchTerm.trim().toLowerCase();
    if (!query) {
      return this.definitions;
    }
    return this.definitions.filter(
      (def) =>
        def.credentialType.toLowerCase().includes(query) ||
        def.id.toLowerCase().includes(query)
    );
  }

  loadDefinitions(): void {
    this.isLoading = true;
    this.errorMessage = null;

    this.definitionsService.listDefinitions(this.selectedStatus).subscribe({
      next: (items) => {
        this.definitions = items;
        this.isLoading = false;
      },
      error: () => {
        this.errorMessage = 'Failed to load credential definitions. Please try again.';
        this.isLoading = false;
      },
    });
  }

  onStatusChange(): void {
    this.loadDefinitions();
  }

  viewDetail(def: CredentialDefinition): void {
    this.router.navigate(['/credentials', def.id]);
  }

  editDefinition(def: CredentialDefinition): void {
    if (!def.editable) {
      return;
    }
    this.router.navigate(['/credentials', def.id, 'edit']);
  }

  toggleStatus(def: CredentialDefinition): void {
    if (def.status === 'REVOKED') {
      return;
    }
    const action$ =
      def.status === 'ACTIVE'
        ? this.definitionsService.deactivateDefinition(def.id)
        : this.definitionsService.activateDefinition(def.id);
    const label = def.status === 'ACTIVE' ? 'deactivated' : 'activated';

    action$.subscribe({
      next: () => {
        this.snackbar.showSuccess(`Credential definition "${def.credentialType}" ${label}.`);
        this.loadDefinitions();
      },
      error: (err) => {
        this.snackbar.showError(err?.error?.detail || `Failed to update status.`);
      },
    });
  }

  confirmDeleteOrRevoke(def: CredentialDefinition): void {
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
            } else {
              this.snackbar.showSuccess(`Deleted credential definition "${def.credentialType}".`);
            }
            this.loadDefinitions();
          },
          error: (err) => {
            this.snackbar.showError(err?.error?.detail || 'Failed to delete/revoke credential definition.');
          },
        });
      });
  }

  claimsSummary(def: CredentialDefinition): string {
    const defaultsCount = Object.keys(def.defaultClaims || {}).length;
    const rulesCount = (def.claimRules || []).length;
    return `${defaultsCount} default / ${rulesCount} rules`;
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
}

