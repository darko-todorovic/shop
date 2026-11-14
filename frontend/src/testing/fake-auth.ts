import { computed, signal } from '@angular/core';

// A stand-in for AuthService in tests: signals the test sets, and login/logout that only record their calls. A
// logged-in fake user is a customer unless the test gives other roles.
// (src/testing is left out of the app build: only tests use it)
export function fakeAuth(username?: string, roles: string[] = ['customer']) {
  const loggedIn = signal(username !== undefined);
  const userRoles = signal(roles);
  return {
    loggedIn,
    username: signal<string | undefined>(username),
    roles: userRoles,
    isCustomer: computed(() => loggedIn() && userRoles().includes('customer')),
    isAdmin: computed(() => loggedIn() && userRoles().includes('admin')),
    login: vi.fn(() => Promise.resolve()),
    logout: vi.fn(() => Promise.resolve()),
  };
}

export type FakeAuth = ReturnType<typeof fakeAuth>;
