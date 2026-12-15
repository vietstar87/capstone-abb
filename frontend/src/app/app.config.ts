import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZoneChangeDetection,
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { OAuthStorage, provideOAuthClient } from 'angular-oauth2-oidc';

import { routes } from './app.routes';
import { AuthService } from './core/auth/auth.service';
import { MemoryOAuthStorage } from './core/auth/memory-oauth-storage';
import { RuntimeConfigService } from './core/config/runtime-config';
import { bearerInterceptor } from './core/http/bearer.interceptor';
import { errorInterceptor } from './core/http/error.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withInterceptors([bearerInterceptor, errorInterceptor])),
    provideOAuthClient(),
    { provide: OAuthStorage, useFactory: () => new MemoryOAuthStorage() },
    provideAppInitializer(async () => {
      // inject() is only valid synchronously: resolve both services before the first await
      const config = inject(RuntimeConfigService);
      const auth = inject(AuthService);
      await config.load();
      await auth.init();
    }),
  ],
};
