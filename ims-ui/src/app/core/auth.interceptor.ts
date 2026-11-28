import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth.service';

function isPublicAuthUrl(url: string): boolean {
  return (
    url.includes('/api/v1/auth/login') || url.includes('/api/v1/auth/refresh')
  );
}

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const token = auth.accessToken();
  const publicAuth = isPublicAuthUrl(req.url);

  const outbound =
    !token || publicAuth
      ? req
      : req.clone({
          setHeaders: { Authorization: `Bearer ${token}` },
        });

  return next(outbound).pipe(
    catchError((err: unknown) => {
      if (
        err instanceof HttpErrorResponse &&
        err.status === 401 &&
        !publicAuth &&
        auth.isAuthenticated()
      ) {
        auth.clearLocalSession();
        void router.navigate(['/login'], {
          queryParams: { reason: 'session' },
          replaceUrl: true,
        });
      }
      return throwError(() => err);
    }),
  );
};
