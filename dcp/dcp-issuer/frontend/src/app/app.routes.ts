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
    path: 'credentials',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/credential-definitions/credential-definitions-list/credential-definitions-list.component'
      ).then((m) => m.CredentialDefinitionsListComponent),
  },
  {
    path: 'credentials/new',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/credential-definitions/credential-definition-form/credential-definition-form.component'
      ).then((m) => m.CredentialDefinitionFormComponent),
  },
  {
    path: 'credentials/:credentialId',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/credential-definitions/credential-definition-detail/credential-definition-detail.component'
      ).then((m) => m.CredentialDefinitionDetailComponent),
  },
  {
    path: 'credentials/:credentialId/edit',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/credential-definitions/credential-definition-form/credential-definition-form.component'
      ).then((m) => m.CredentialDefinitionFormComponent),
  },
  {
    path: 'did-document',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./components/did-document/did-document.component').then(
        (m) => m.DidDocumentComponent
      ),
  },
  {
    path: 'keys',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./components/key-management/key-management.component').then(
        (m) => m.KeyManagementComponent
      ),
  },
  {
    path: 'status-lists',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/status-lists/status-lists-list/status-lists-list.component'
      ).then((m) => m.StatusListsListComponent),
  },
  {
    path: 'status-lists/:listId',
    canActivate: [authGuard],
    loadComponent: () =>
      import(
        './components/status-lists/status-list-detail/status-list-detail.component'
      ).then((m) => m.StatusListDetailComponent),
  },
  {
    path: 'audit',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./components/audit-trail/audit-trail.component').then(
        (m) => m.AuditTrailComponent
      ),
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
