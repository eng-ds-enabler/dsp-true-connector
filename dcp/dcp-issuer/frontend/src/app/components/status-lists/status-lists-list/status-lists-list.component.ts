import { Component, OnInit, inject } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { Router } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatTableModule } from '@angular/material/table';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { StatusListSummary } from '../../../models/status-list.model';
import { StatusListsService } from '../../../services/status-lists/status-lists.service';

@Component({
  selector: 'app-status-lists-list',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    MatCardModule,
    MatTableModule,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './status-lists-list.component.html',
  styleUrls: ['./status-lists-list.component.css'],
})
export class StatusListsListComponent implements OnInit {
  private readonly statusListsService = inject(StatusListsService);
  private readonly router = inject(Router);

  readonly displayedColumns = [
    'id',
    'profile',
    'statusPurpose',
    'allocated',
    'revokedCount',
    'createdAt',
    'actions',
  ];

  lists: StatusListSummary[] = [];
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadLists();
  }

  loadLists(): void {
    this.isLoading = true;
    this.errorMessage = null;

    this.statusListsService.listStatusLists().subscribe({
      next: (items) => {
        this.lists = items;
        this.isLoading = false;
      },
      error: () => {
        this.errorMessage = 'Failed to load status lists. Please try again.';
        this.isLoading = false;
      },
    });
  }

  viewDetails(list: StatusListSummary): void {
    this.router.navigate(['/status-lists', list.id]);
  }
}
