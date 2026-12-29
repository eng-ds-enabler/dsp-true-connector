import { Routes } from '@angular/router';
import { authGuard, loginGuard } from './services/auth/auth.guard';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [loginGuard],
    loadComponent: () =>
      import('./components/login/login.component').then((m) => m.LoginComponent),
  },
  {
    path: 'home',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./components/home/home.component').then((m) => m.HomeComponent),
  },
  {
    path: 'requests',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/credential-requests/credential-requests-list/credential-requests-list.component'
      ).then((m) => m.CredentialRequestsListComponent),
  },
  {
    path: 'requests/:requestId',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/credential-requests/credential-request-detail/credential-request-detail.component'
      ).then((m) => m.CredentialRequestDetailComponent),
  },
  {
    path: '',
    redirectTo: 'home',
    pathMatch: 'full',
  },
  {
    path: '**',
    redirectTo: 'home',
  },
];
