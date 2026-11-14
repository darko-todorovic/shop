import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { AuthService } from './auth/auth-service';

// The shell, with a fake AuthService: the toolbar's content depends only on who is logged in
describe('App', () => {
  const auth = {
    loggedIn: signal(false),
    username: signal<string | undefined>(undefined),
    isAdmin: signal(false),
    login: vi.fn(() => Promise.resolve()),
    logout: vi.fn(() => Promise.resolve()),
  };

  beforeEach(async () => {
    auth.loggedIn.set(false);
    auth.username.set(undefined);
    auth.login.mockClear();
    auth.logout.mockClear();
    await TestBed.configureTestingModule({
      imports: [App],
      // routerLink needs a router; no routes are needed to build its link
      providers: [provideRouter([]), { provide: AuthService, useValue: auth }],
    }).compileComponents();
  });

  it('should show the shop name in the toolbar, linking to the home page', async () => {
    const toolbar = await render();

    const brand = toolbar.querySelector('a.brand');
    expect(brand?.textContent).toContain('Shop');
    expect(brand?.getAttribute('href')).toBe('/');
  });

  it('offers a login when nobody is logged in, and comes back to the same page', async () => {
    const toolbar = await render();

    button(toolbar, 'Log in').click();

    expect(auth.login).toHaveBeenCalledWith('/');
    expect(toolbar.textContent).not.toContain('Log out');
  });

  it("shows the logged-in user's name and a logout", async () => {
    auth.loggedIn.set(true);
    auth.username.set('alice');
    const toolbar = await render();

    expect(toolbar.textContent).toContain('alice');
    button(toolbar, 'Log out').click();

    expect(auth.logout).toHaveBeenCalled();
    expect(toolbar.textContent).not.toContain('Log in');
  });

  async function render(): Promise<HTMLElement> {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    return (fixture.nativeElement as HTMLElement).querySelector('mat-toolbar')!;
  }

  function button(toolbar: HTMLElement, text: string): HTMLButtonElement {
    return [...toolbar.querySelectorAll('button')].find((b) => b.textContent?.trim() === text)!;
  }
});
