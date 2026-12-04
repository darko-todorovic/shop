import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeAuth, FakeAuth } from '../testing/fake-auth';
import { App } from './app';
import { AuthService } from './auth/auth-service';

// The shell, with a fake AuthService (the toolbar's content depends on who is logged in), the real CartStore (for
// the badge) and a fake backend
describe('App', () => {
  let auth: FakeAuth;
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    auth = fakeAuth();
    await TestBed.configureTestingModule({
      imports: [App],
      // routerLink needs a router; no routes are needed to build its link
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('should show the shop name in the toolbar, linking to the home page', async () => {
    const toolbar = await render();

    const brand = toolbar.querySelector('a.brand');
    expect(brand?.textContent).toContain('Prodavnica');
    expect(brand?.getAttribute('href')).toBe('/');
  });

  it('offers a login when nobody is logged in, and comes back to the same page', async () => {
    const toolbar = await render();

    button(toolbar, 'Log in').click();

    expect(auth.login).toHaveBeenCalledWith('/');
    expect(toolbar.textContent).not.toContain('Log out');
    expect(toolbar.querySelector('a[aria-label="Cart"]')).toBeNull();
  });

  it("shows the logged-in user's name, a logout, and the cart with how many pieces are in it", async () => {
    auth.loggedIn.set(true);
    auth.username.set('alice');
    const toolbar = await render();
    httpTesting.expectOne('http://localhost:8080/api/cart').flush({
      customerId: 'alice-id',
      items: [
        { productId: 1, name: 'Clean Code', unitPrice: 39.9, quantity: 2, lineTotal: 79.8 },
        { productId: 7, name: 'Uno', unitPrice: 9.99, quantity: 1, lineTotal: 9.99 },
      ],
      total: 89.79,
    });
    await vi.waitFor(() => expect(toolbar.querySelector('.mat-badge-content')?.textContent).toBe('3'));

    expect(toolbar.textContent).toContain('alice');
    expect(toolbar.querySelector('a[aria-label="Cart"]')?.getAttribute('href')).toBe('/cart');
    const myOrders = [...toolbar.querySelectorAll('a')].find((a) => a.textContent?.trim() === 'My orders');
    expect(myOrders?.getAttribute('href')).toBe('/orders');
    expect(toolbar.textContent).not.toContain('Admin');
    button(toolbar, 'Log out').click();
    expect(auth.logout).toHaveBeenCalled();
    expect(toolbar.textContent).not.toContain('Log in');
  });

  it('shows an admin (bob: no customer role) the admin pages, and no cart or orders', async () => {
    auth.roles.set(['admin']);
    auth.loggedIn.set(true);
    auth.username.set('bob');
    const toolbar = await render();

    const admin = [...toolbar.querySelectorAll('a')].find((a) => a.textContent?.trim() === 'Admin');
    expect(admin?.getAttribute('href')).toBe('/admin/products');
    expect(toolbar.querySelector('a[aria-label="Cart"]')).toBeNull();
    expect(toolbar.textContent).not.toContain('My orders');
    httpTesting.expectNone('http://localhost:8080/api/cart'); // only customers have a cart
  });

  async function render(): Promise<HTMLElement> {
    const fixture = TestBed.createComponent(App);
    fixture.autoDetectChanges();
    TestBed.tick();
    return (fixture.nativeElement as HTMLElement).querySelector('mat-toolbar')!;
  }

  function button(toolbar: HTMLElement, text: string): HTMLButtonElement {
    return [...toolbar.querySelectorAll('button')].find((b) => b.textContent?.trim() === text)!;
  }
});
