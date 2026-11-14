import { signal } from '@angular/core';

// A stand-in for AuthService in tests: signals the test sets, and login/logout that only record their calls.
// (src/testing is left out of the app build: only tests use it)
export function fakeAuth(username?: string, admin = false) {
  return {
    loggedIn: signal(username !== undefined),
    username: signal<string | undefined>(username),
    isAdmin: signal(admin),
    login: vi.fn(() => Promise.resolve()),
    logout: vi.fn(() => Promise.resolve()),
  };
}

export type FakeAuth = ReturnType<typeof fakeAuth>;
