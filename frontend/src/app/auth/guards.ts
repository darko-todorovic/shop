import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { createAuthGuard } from 'keycloak-angular';

// Route guards: the router asks them before it opens a page. They only keep the UI tidy; the real protection is the
// token check in the gateway and in the services

// Pages for customers (cart, orders) and for admins (catalog management). Without a login: Keycloak's login page
// first, then back to this URL. Logged in without the role: the product list
export const customerGuard = guardForRole('customer');
export const adminGuard = guardForRole('admin');

function guardForRole(role: string): CanActivateFn {
  return createAuthGuard<CanActivateFn>(async (_route, state, { authenticated, grantedRoles, keycloak }) => {
    // inject() works only before the first await: the router calls the guard in its injection context
    const router = inject(Router);
    if (!authenticated) {
      await keycloak.login({ redirectUri: window.location.origin + state.url });
      return false;
    }
    return grantedRoles.realmRoles.includes(role) ? true : router.parseUrl('/products');
  });
}
