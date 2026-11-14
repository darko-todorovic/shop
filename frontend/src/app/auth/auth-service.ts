import { computed, inject, Injectable } from '@angular/core';
import { KEYCLOAK_EVENT_SIGNAL } from 'keycloak-angular';
import Keycloak from 'keycloak-js';

// Who is logged in, for the rest of the app. Pages ask this service instead of keycloak-js, so their tests need no
// Keycloak
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly keycloak = inject(Keycloak);
  // A signal that changes on every Keycloak event: ready, logged in, token refreshed, logged out, ...
  private readonly keycloakEvent = inject(KEYCLOAK_EVENT_SIGNAL);

  // keycloak-js keeps its state in plain fields, not signals. Reading the event signal first makes each computed
  // recalculate after every event, when those fields may have changed
  readonly loggedIn = computed(() => {
    this.keycloakEvent();
    return this.keycloak.authenticated === true;
  });
  readonly username = computed(() => {
    this.keycloakEvent();
    return this.keycloak.tokenParsed?.['preferred_username'] as string | undefined;
  });
  // Roles only show or hide parts of the UI: the services check the role in the token again on every request.
  // A customer has a cart and orders; an admin manages the catalog (bob is only an admin)
  readonly isCustomer = computed(() => this.hasRole('customer'));
  readonly isAdmin = computed(() => this.hasRole('admin'));

  private hasRole(role: string): boolean {
    this.keycloakEvent();
    return this.keycloak.authenticated === true && this.keycloak.hasRealmRole(role);
  }

  // To Keycloak's login page; back to `returnTo` (a URL in this app) afterwards
  login(returnTo = '/'): Promise<void> {
    return this.keycloak.login({ redirectUri: window.location.origin + returnTo });
  }

  // Ends the Keycloak session too (not only in this tab), then back to the shop
  logout(): Promise<void> {
    return this.keycloak.logout({ redirectUri: window.location.origin });
  }
}
