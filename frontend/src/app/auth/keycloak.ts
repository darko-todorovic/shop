import { EnvironmentProviders } from '@angular/core';
import {
  AutoRefreshTokenService,
  IncludeBearerTokenCondition,
  provideKeycloak,
  UserActivityService,
  withAutoRefreshToken,
} from 'keycloak-angular';
import { environment } from '../../environments/environment';

// Logging in with Keycloak: OpenID Connect's authorization code flow with PKCE. keycloak-js sends the browser to
// Keycloak's login page, Keycloak sends it back with a one-time code, and keycloak-js trades the code (plus the PKCE
// secret it made up before leaving) for the tokens. The tokens live only in memory: a reload logs in again silently
export function provideKeycloakLogin(): EnvironmentProviders {
  return provideKeycloak({
    config: environment.keycloak,
    // Before the app starts: ask Keycloak, in a hidden iframe, whether this browser is still logged in. Never forces
    // a login: the shop can be browsed without one. If Keycloak cannot be reached, the app starts logged out
    initOptions: {
      onLoad: 'check-sso',
      silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
      pkceMethod: 'S256',
    },
    // The access token lives 5 minutes (the realm's setting). When it runs out, a fresh one is fetched with the
    // refresh token, but only for a user who did something in the last 30 minutes (Keycloak's own idle timeout);
    // otherwise the user is logged out
    features: [
      withAutoRefreshToken({
        sessionTimeout: 30 * 60 * 1000,
        onInactivityTimeout: 'logout',
        logoutOptions: { redirectUri: window.location.origin },
      }),
    ],
    providers: [AutoRefreshTokenService, UserActivityService],
  });
}

// The requests that get the user's token: only those to our own API, never to Keycloak, Stripe or any other site
export const apiRequests: IncludeBearerTokenCondition = {
  urlPattern: new RegExp(`^${escapeRegExp(environment.apiUrl)}(/.*)?$`),
};

// The API address as a pattern that matches exactly that text: in a real domain name (shop.example.com), "." must
// match only a dot, not any character
function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
