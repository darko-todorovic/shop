import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { createAuthGuard } from 'keycloak-angular';

// Route guards: the router asks them before it opens a page. They only keep the UI tidy; the real protection is the
// token check in the gateway and in the services

// Pages for a logged-in user (cart, orders): without a login, Keycloak's login page first, then back to this URL
export const loggedInGuard = createAuthGuard<CanActivateFn>(
  async (_route, state, { authenticated, keycloak }) => {
    if (authenticated) {
      return true;
    }
    await keycloak.login({ redirectUri: window.location.origin + state.url });
    return false;
  },
);

// Admin pages: logged in, and with the realm role "admin". Anyone else goes to the product list
export const adminGuard = createAuthGuard<CanActivateFn>(
  async (_route, state, { authenticated, grantedRoles, keycloak }) => {
    // inject() works only before the first await: the router calls the guard in its injection context
    const router = inject(Router);
    if (!authenticated) {
      await keycloak.login({ redirectUri: window.location.origin + state.url });
      return false;
    }
    return grantedRoles.realmRoles.includes('admin') ? true : router.parseUrl('/products');
  },
);
