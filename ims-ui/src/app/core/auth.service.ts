import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { firstValueFrom, Observable } from 'rxjs';
import { tap } from 'rxjs/operators';
import { environment } from '../../environments/environment';
import { normalizeLogoType } from '../features/institutes/institute.service';

export interface AuthUser {
  id: number;
  username: string;
  email: string;
  firstName?: string | null;
  lastName?: string | null;
  instituteId: number | null;
  instituteName?: string | null;
  instituteCode?: string | null;
  avatarUrl?: string | null;
  avatarDownloadUrl?: string | null;
  roles: string[];
  permissions: string[];
}

export interface AuthTokens {
  accessToken: string;
  refreshToken: string;
  user: AuthUser;
}

export interface UserProfile {
  id: number;
  username: string;
  firstName: string | null;
  lastName: string | null;
  email: string;
  phone: string | null;
  addressLine1: string | null;
  addressLine2: string | null;
  city: string | null;
  state: string | null;
  postalCode: string | null;
  country: string | null;
  avatarUrl: string | null;
  avatarDownloadUrl: string | null;
}

interface AvatarUploadInit {
  storageKey: string;
  uploadUrl: string;
  expiresAt: string;
  headers: Record<string, string>;
}

const MAX_AVATAR_BYTES = 5 * 1024 * 1024;

export type UpdateProfilePayload = {
  firstName?: string | null;
  lastName?: string | null;
  email: string;
  phone?: string | null;
  addressLine1?: string | null;
  addressLine2?: string | null;
  city?: string | null;
  state?: string | null;
  postalCode?: string | null;
  country?: string | null;
};

const ACCESS_KEY = 'ims.accessToken';
const REFRESH_KEY = 'ims.refreshToken';
const USER_KEY = 'ims.user';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  readonly user = signal<AuthUser | null>(this.readUser());

  login(username: string, password: string): Observable<AuthTokens> {
    return this.http
      .post<AuthTokens>(`${environment.apiBaseUrl}/api/v1/auth/login`, { username, password })
      .pipe(tap((tokens) => this.persist(tokens)));
  }

  changePassword(currentPassword: string, newPassword: string): Observable<void> {
    return this.http.post<void>(`${environment.apiBaseUrl}/api/v1/auth/change-password`, {
      currentPassword,
      newPassword,
    });
  }

  getProfile(): Observable<UserProfile> {
    return this.http.get<UserProfile>(`${environment.apiBaseUrl}/api/v1/auth/profile`);
  }

  updateProfile(payload: UpdateProfilePayload): Observable<UserProfile> {
    return this.http
      .put<UserProfile>(`${environment.apiBaseUrl}/api/v1/auth/profile`, payload)
      .pipe(tap((profile) => this.applyProfileToSession(profile)));
  }

  async uploadAvatar(file: File): Promise<UserProfile> {
    if (file.size > MAX_AVATAR_BYTES) {
      throw new Error('Photo exceeds the maximum size of 5 MB.');
    }
    const contentType = normalizeLogoType(file);
    if (!contentType) {
      throw new Error('Photo must be JPEG or PNG.');
    }
    const init = await firstValueFrom(
      this.http.post<AvatarUploadInit>(`${environment.apiBaseUrl}/api/v1/auth/profile/avatar/uploads`, {
        fileName: file.name,
        contentType,
        fileSize: file.size,
      }),
    );
    const putHeaders: Record<string, string> = { ...(init.headers ?? {}) };
    if (!putHeaders['Content-Type']) {
      putHeaders['Content-Type'] = contentType;
    }
    const put = await fetch(init.uploadUrl, {
      method: 'PUT',
      headers: putHeaders,
      body: file,
    });
    if (!put.ok) {
      throw new Error(`Object storage rejected the upload (${put.status}).`);
    }
    const profile = await firstValueFrom(
      this.http.post<UserProfile>(`${environment.apiBaseUrl}/api/v1/auth/profile/avatar/complete`, {
        storageKey: init.storageKey,
      }),
    );
    this.applyProfileToSession(profile);
    return profile;
  }

  /** Merge profile fields into the cached session user (names, email, avatar). */
  applyProfileToSession(profile: UserProfile): void {
    const current = this.user();
    if (!current) {
      return;
    }
    const next: AuthUser = {
      ...current,
      email: profile.email,
      firstName: profile.firstName,
      lastName: profile.lastName,
      avatarUrl: profile.avatarUrl,
      avatarDownloadUrl: profile.avatarDownloadUrl,
    };
    localStorage.setItem(USER_KEY, JSON.stringify(next));
    this.user.set(next);
  }

  logout(): void {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    if (refreshToken) {
      this.http
        .post(`${environment.apiBaseUrl}/api/v1/auth/logout`, { refreshToken })
        .subscribe({ error: () => undefined });
    }
    this.clearLocalSession();
    void this.router.navigateByUrl('/login');
  }

  /** Drop tokens locally without calling logout API (e.g. after 401). */
  clearLocalSession(): void {
    localStorage.removeItem(ACCESS_KEY);
    localStorage.removeItem(REFRESH_KEY);
    localStorage.removeItem(USER_KEY);
    this.user.set(null);
  }

  accessToken(): string | null {
    return localStorage.getItem(ACCESS_KEY);
  }

  isAuthenticated(): boolean {
    return !!this.accessToken();
  }

  hasRole(role: string): boolean {
    return this.user()?.roles?.includes(role) ?? false;
  }

  hasPermission(permission: string): boolean {
    return this.user()?.permissions?.includes(permission) ?? false;
  }

  isPlatformAdmin(): boolean {
    return this.hasRole('PLATFORM_ADMIN');
  }

  /** Default landing route after login / guest redirect. */
  homePath(): string {
    return this.isPlatformAdmin() ? '/institutes' : '/dashboard';
  }

  private persist(tokens: AuthTokens): void {
    localStorage.setItem(ACCESS_KEY, tokens.accessToken);
    localStorage.setItem(REFRESH_KEY, tokens.refreshToken);
    localStorage.setItem(USER_KEY, JSON.stringify(tokens.user));
    this.user.set(tokens.user);
  }

  private readUser(): AuthUser | null {
    const raw = localStorage.getItem(USER_KEY);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as AuthUser;
    } catch {
      return null;
    }
  }
}
