import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, RouterStateSnapshot, UrlTree } from '@angular/router';
import Keycloak from 'keycloak-js';
import { adminGuard, customerGuard } from './guards';

// The guards over a fake keycloak-js, called the way the router calls them
describe('guards', () => {
  const keycloak = {
    authenticated: false as boolean,
    realmAccess: { roles: [] as string[] },
    resourceAccess: {},
    login: vi.fn(() => Promise.resolve()),
  };
  const route = {} as ActivatedRouteSnapshot;
  const state = { url: '/cart' } as RouterStateSnapshot;

  beforeEach(() => {
    Object.assign(keycloak, { authenticated: false, realmAccess: { roles: [] } });
    keycloak.login.mockClear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: Keycloak, useValue: keycloak }],
    });
  });

  describe('customerGuard', () => {
    it('lets a customer in', async () => {
      Object.assign(keycloak, { authenticated: true, realmAccess: { roles: ['customer'] } });

      expect(await run(customerGuard)).toBe(true);
      expect(keycloak.login).not.toHaveBeenCalled();
    });

    it('sends a logged-in user without the customer role (an admin) to the product list', async () => {
      Object.assign(keycloak, { authenticated: true, realmAccess: { roles: ['admin'] } });

      const result = await run(customerGuard);

      expect(result instanceof UrlTree && result.toString()).toBe('/products');
    });

    it("sends someone who is not logged in to Keycloak's login, with a way back to the page they wanted", async () => {
      expect(await run(customerGuard)).toBe(false);
      expect(keycloak.login).toHaveBeenCalledWith({ redirectUri: `${window.location.origin}/cart` });
    });
  });

  describe('adminGuard', () => {
    it('lets an admin in', async () => {
      Object.assign(keycloak, { authenticated: true, realmAccess: { roles: ['customer', 'admin'] } });

      expect(await run(adminGuard)).toBe(true);
    });

    it('sends a customer to the product list', async () => {
      Object.assign(keycloak, { authenticated: true, realmAccess: { roles: ['customer'] } });

      const result = await run(adminGuard);

      expect(result instanceof UrlTree && result.toString()).toBe('/products');
    });

    it("sends someone who is not logged in to Keycloak's login", async () => {
      expect(await run(adminGuard)).toBe(false);
      expect(keycloak.login).toHaveBeenCalled();
    });
  });

  function run(guard: typeof customerGuard) {
    return TestBed.runInInjectionContext(() => guard(route, state)) as Promise<boolean | UrlTree>;
  }
});
