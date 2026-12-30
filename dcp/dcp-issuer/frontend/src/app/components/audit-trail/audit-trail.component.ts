import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatTableModule } from '@angular/material/table';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { AuditEvent } from '../../models/audit-event.model';
import { AuditService } from '../../services/audit/audit.service';

@Component({
  selector: 'app-audit-trail',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    FormsModule,
    MatCardModule,
    MatTableModule,
    MatButtonModule,
    MatIconModule,
    MatFormFieldModule,
    MatSelectModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './audit-trail.component.html',
  styleUrls: ['./audit-trail.component.css'],
})
export class AuditTrailComponent implements OnInit {
  private readonly auditService = inject(AuditService);

  readonly displayedColumns = [
    'timestamp',
    'eventType',
    'description',
    'holderDid',
    'requestId',
  ];

  readonly eventTypeOptions = [
    { value: '', label: 'All event types' },
    { value: 'CREDENTIAL_REQUEST_RECEIVED', label: 'Credential Request Received' },
    { value: 'CREDENTIAL_APPROVED', label: 'Credential Approved' },
    { value: 'CREDENTIAL_DELIVERED', label: 'Credential Delivered' },
    { value: 'CREDENTIAL_DENIED', label: 'Credential Denied' },
    { value: 'CREDENTIAL_REVOKED', label: 'Credential Revoked' },
    { value: 'KEY_ROTATED', label: 'Key Rotated' },
  ];

  selectedEventType = '';
  events: AuditEvent[] = [];
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadEvents();
  }

  loadEvents(): void {
    this.isLoading = true;
    this.errorMessage = null;

    this.auditService.listEvents(this.selectedEventType).subscribe({
      next: (items) => {
        this.events = items;
        this.isLoading = false;
      },
      error: () => {
        this.errorMessage = 'Failed to load audit events. Please try again.';
        this.isLoading = false;
      },
    });
  }

  onEventTypeChange(): void {
    this.loadEvents();
  }
}
