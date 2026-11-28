import { Component, DestroyRef, HostListener, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs/operators';
import { AuthService } from '../core/auth.service';
import { InstituteService } from '../features/institutes/institute.service';

const MOBILE_MAX = 767;

@Component({
  selector: 'app-admin-layout',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './admin-layout.html',
  styleUrl: './admin-layout.scss',
})
export class AdminLayout implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly institutesApi = inject(InstituteService);
  readonly auth = inject(AuthService);

  /** Desktop: expanded vs icon rail. Mobile: drawer open vs closed. */
  readonly sidebarOpen = signal(true);
  readonly isMobile = signal(false);
  readonly reportsMenuOpen = signal(false);
  readonly reportsRouteActive = signal(false);
  readonly userMenuOpen = signal(false);
  readonly brandLogoUrl = signal<string | null>(null);
  readonly brandTitle = signal('Institute Management System');
  readonly currentYear = new Date().getFullYear();

  ngOnInit(): void {
    this.syncViewport();
    this.syncReportsMenu(this.router.url);
    this.loadBranding();
    this.refreshProfileMedia();
    const mq = window.matchMedia(`(max-width: ${MOBILE_MAX}px)`);
    const onChange = () => this.syncViewport();
    mq.addEventListener('change', onChange);
    this.destroyRef.onDestroy(() => mq.removeEventListener('change', onChange));

    this.router.events
      .pipe(
        filter((e): e is NavigationEnd => e instanceof NavigationEnd),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((e) => {
        this.syncReportsMenu(e.urlAfterRedirects);
        this.userMenuOpen.set(false);
        if (this.isMobile()) {
          this.sidebarOpen.set(false);
        }
      });
  }

  toggleReportsMenu(): void {
    if (!this.sidebarOpen() && !this.isMobile()) {
      this.sidebarOpen.set(true);
      this.reportsMenuOpen.set(true);
      return;
    }
    this.reportsMenuOpen.update((open) => !open);
  }

  private syncReportsMenu(url: string): void {
    const onReports = url.includes('/reports') || url.includes('/finance-reports');
    this.reportsRouteActive.set(onReports);
    if (onReports) {
      this.reportsMenuOpen.set(true);
    }
  }

  toggleSidebar(): void {
    this.sidebarOpen.update((open) => !open);
  }

  closeSidebar(): void {
    this.sidebarOpen.set(false);
  }

  onNavClick(): void {
    if (this.isMobile()) {
      this.closeSidebar();
    }
  }

  openSidebar(): void {
    this.sidebarOpen.set(true);
  }

  @HostListener('document:click')
  onDocumentClick(): void {
    this.userMenuOpen.set(false);
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.userMenuOpen.set(false);
  }

  toggleUserMenu(event: MouseEvent): void {
    event.stopPropagation();
    this.userMenuOpen.update((open) => !open);
  }

  displayName(): string {
    const user = this.auth.user();
    if (!user) {
      return 'User';
    }
    const first = (user.firstName ?? '').trim();
    const last = (user.lastName ?? '').trim();
    if (first && last) {
      return `${first} ${last}`;
    }
    if (first) {
      return first;
    }
    return user.username || 'User';
  }

  userEmail(): string | null {
    const email = (this.auth.user()?.email ?? '').trim();
    return email || null;
  }

  avatarInitial(): string {
    const name = this.displayName();
    return (name.charAt(0) || 'U').toUpperCase();
  }

  closeUserMenu(): void {
    this.userMenuOpen.set(false);
  }

  logout(): void {
    this.userMenuOpen.set(false);
    this.auth.logout();
  }

  private syncViewport(): void {
    const mobile = window.innerWidth <= MOBILE_MAX;
    this.isMobile.set(mobile);
    // Mobile starts with drawer closed; desktop starts expanded.
    this.sidebarOpen.set(!mobile);
  }

  private loadBranding(): void {
    const user = this.auth.user();
    if (!user?.instituteId) {
      this.brandTitle.set('Institute Management System');
      this.brandLogoUrl.set(null);
      return;
    }
    if (user.instituteName) {
      this.brandTitle.set(user.instituteName);
    }
    this.institutesApi.currentBranding().subscribe({
      next: (branding) => {
        this.brandTitle.set(
          branding.name || user.instituteName || 'Institute Management System',
        );
        this.brandLogoUrl.set(branding.iconDownloadUrl || null);
      },
      error: () => {
        this.brandLogoUrl.set(null);
      },
    });
  }

  private refreshProfileMedia(): void {
    // Refresh presigned avatar URL (and names) after login / page load.
    this.auth.getProfile().subscribe({
      next: (profile) => this.auth.applyProfileToSession(profile),
      error: () => undefined,
    });
  }
}
