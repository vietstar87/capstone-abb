import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { AuthService } from '../auth/auth.service';
import { RuntimeConfigService } from '../config/runtime-config';

/** Attaches the access token only to our own API origins. */
export const bearerInterceptor: HttpInterceptorFn = (req, next) => {
  const bases = inject(RuntimeConfigService).apiBases();
  if (!bases.some((b) => req.url.startsWith(b + '/'))) {
    return next(req);
  }
  const token = inject(AuthService).accessToken;
  return next(token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req);
};
