import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Observable, tap } from 'rxjs';

export interface AdminUserProfile {
  username: string;
  authorities: string[];
}

const AUTH_HEADER_KEY = 'dcp_issuer_auth_header';
const USER_PROFILE_KEY = 'dcp_issuer_user_profile';

@Injectable({
  providedIn: 'root',
})
export class AuthService {
  private readonly http = inject(HttpClient);

  get isAuthenticated(): boolean {
    return this.getAuthHeader() !== null && this.getUserProfile() !== null;
  }

  getAuthHeader(): string | null {
    return sessionStorage.getItem(AUTH_HEADER_KEY);
  }

  getUserProfile(): AdminUserProfile | null {
    const raw = sessionStorage.getItem(USER_PROFILE_KEY);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as AdminUserProfile;
    } catch {
      this.clearSession();
      return null;
    }
  }

  login(username: string, password: string): Observable<AdminUserProfile> {
    const authHeader = 'Basic ' + this.encodeBase64(`${username}:${password}`);
    const headers = new HttpHeaders({
      Authorization: authHeader,
      'X-Requested-With': 'XMLHttpRequest',
    });

    return this.http.get<AdminUserProfile>('/api/issuer/auth/me', { headers }).pipe(
      tap((profile) => {
        sessionStorage.setItem(AUTH_HEADER_KEY, authHeader);
        sessionStorage.setItem(USER_PROFILE_KEY, JSON.stringify(profile));
      })
    );
  }

  logout(): void {
    this.clearSession();
  }

  private clearSession(): void {
    sessionStorage.removeItem(AUTH_HEADER_KEY);
    sessionStorage.removeItem(USER_PROFILE_KEY);
  }

  private encodeBase64(value: string): string {
    const bytes = new TextEncoder().encode(value);
    let binary = '';
    for (const byte of bytes) {
      binary += String.fromCharCode(byte);
    }
    return btoa(binary);
  }
}
