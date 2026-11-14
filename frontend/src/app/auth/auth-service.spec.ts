import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { KEYCLOAK_EVENT_SIGNAL, KeycloakEvent, KeycloakEventType } from 'keycloak-angular';
import Keycloak from 'keycloak-js';
import { AuthService } from './auth-service';

// AuthService over a fake keycloak-js: plain fields, like the real one, and an event signal the test fires
describe('AuthService', () => {
  const keycloak = {
    authenticated: false as boolean,
    tokenParsed: undefined as Record<string, unknown> | undefined,
    roles: [] as string[],
    hasRealmRole(role: string) {
      return this.roles.includes(role);
    },
    login: vi.fn(() => Promise.resolve()),
    logout: vi.fn(() => Promise.resolve()),
  };
  const keycloakEvent = signal<KeycloakEvent>({ type: KeycloakEventType.Ready });
  let auth: AuthService;

  beforeEach(() => {
    Object.assign(keycloak, { authenticated: false, tokenParsed: undefined, roles: [] });
    TestBed.configureTestingModule({
      providers: [
        { provide: Keycloak, useValue: keycloak },
        { provide: KEYCLOAK_EVENT_SIGNAL, useValue: keycloakEvent },
      ],
    });
    auth = TestBed.inject(AuthService);
  });

  it('is logged out until Keycloak reports a login', () => {
    expect(auth.loggedIn()).toBe(false);
    expect(auth.username()).toBeUndefined();
    expect(auth.isAdmin()).toBe(false);
  });

  it("follows Keycloak's events: after a login, the user's name and roles", () => {
    expect(auth.loggedIn()).toBe(false);
    expect(auth.username()).toBeUndefined();
    expect(auth.isAdmin()).toBe(false);

    logIn('bob', ['admin']);

    expect(auth.loggedIn()).toBe(true);
    expect(auth.username()).toBe('bob');
    expect(auth.isAdmin()).toBe(true);
    expect(auth.isCustomer()).toBe(false);
  });

  it('a customer is not an admin', () => {
    logIn('alice', ['customer']);

    expect(auth.isCustomer()).toBe(true);
    expect(auth.isAdmin()).toBe(false);
  });

  it('logs in with a way back to the page the user was on', async () => {
    await auth.login('/cart');

    expect(keycloak.login).toHaveBeenCalledWith({ redirectUri: `${window.location.origin}/cart` });
  });

  it('logs out back to the shop', async () => {
    await auth.logout();

    expect(keycloak.logout).toHaveBeenCalledWith({ redirectUri: window.location.origin });
  });

  // What keycloak-js does after a login: it fills its fields, then fires an event
  function logIn(username: string, roles: string[]): void {
    Object.assign(keycloak, { authenticated: true, tokenParsed: { preferred_username: username }, roles });
    keycloakEvent.set({ type: KeycloakEventType.AuthSuccess });
  }
});
