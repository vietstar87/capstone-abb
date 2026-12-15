import { AuthConfig } from 'angular-oauth2-oidc';
import { RuntimeConfig } from '../config/runtime-config';

/** Authorization code + PKCE (S256) for the public client `spa`; no refresh token in storage. */
export function buildAuthConfig(cfg: RuntimeConfig, origin: string = window.location.origin): AuthConfig {
  return {
    issuer: cfg.issuer,
    clientId: cfg.clientId,
    redirectUri: origin + '/',
    postLogoutRedirectUri: origin + '/',
    responseType: 'code',
    scope: 'openid profile',
    showDebugInformation: false,
    requireHttps: cfg.issuer.startsWith('https://'),
    strictDiscoveryDocumentValidation: false,
    clearHashAfterLogin: true,
  };
}
