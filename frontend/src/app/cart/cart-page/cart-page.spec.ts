import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeAuth } from '../../../testing/fake-auth';
import { AuthService } from '../../auth/auth-service';
import { Cart, CartItem } from '../cart';
import { CartPage } from './cart-page';

const CART = 'http://localhost:8080/api/cart';

// The cart page with the real CartStore, a logged-in fake user and a fake backend
describe('CartPage', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: fakeAuth('alice') },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('shows each line and the total', async () => {
    const fixture = await openPage(cart([line(1, 'Clean Code', 39.9, 2), line(7, 'Uno', 9.99, 1)]));

    const lines = rows(fixture);
    expect(lines.length).toBe(2);
    expect(lines[0].textContent).toContain('Clean Code');
    expect(lines[0].textContent).toContain('€39.90');
    expect(lines[0].textContent).toContain('€79.80');
    expect(lines[0].querySelector('a')?.getAttribute('href')).toBe('/products/1');
    expect(text(fixture)).toContain('Total: €89.79');
  });

  it('"+" asks for one more and shows the cart from the answer', async () => {
    const fixture = await openPage(cart([line(7, 'Uno', 9.99, 1)]));

    button(fixture, 'One more Uno').click();
    const request = httpTesting.expectOne(`${CART}/items/7`);
    expect(request.request.body).toEqual({ quantity: 2 });
    request.flush(cart([line(7, 'Uno', 9.99, 2)]));
    await settle(fixture);

    expect(rows(fixture)[0].textContent).toContain('€19.98');
  });

  it('"-" on the last piece sends quantity 0, which removes the product', async () => {
    const fixture = await openPage(cart([line(7, 'Uno', 9.99, 1)]));

    button(fixture, 'One less Uno').click();
    const request = httpTesting.expectOne(`${CART}/items/7`);
    expect(request.request.body).toEqual({ quantity: 0 });
    request.flush(cart([]));
    await settle(fixture);

    expect(text(fixture)).toContain('Your cart is empty');
  });

  it('"remove" sends quantity 0', async () => {
    const fixture = await openPage(cart([line(7, 'Uno', 9.99, 3)]));

    button(fixture, 'Remove Uno').click();

    expect(httpTesting.expectOne(`${CART}/items/7`).request.body).toEqual({ quantity: 0 });
  });

  it('tells the customer when a change fails, and keeps the cart as it was', async () => {
    const fixture = await openPage(cart([line(7, 'Uno', 9.99, 1)]));

    button(fixture, 'One more Uno').click();
    httpTesting.expectOne(`${CART}/items/7`).flush('', { status: 503, statusText: 'Service Unavailable' });
    await settle(fixture);

    // The snack bar opens in an overlay on the page, outside the component
    await vi.waitFor(() => expect(document.body.textContent).toContain('The cart could not be changed'));
    expect(rows(fixture)[0].textContent).toContain('€9.99');
  });

  it('says when the cart could not be loaded', async () => {
    const fixture = TestBed.createComponent(CartPage);
    fixture.autoDetectChanges();
    TestBed.tick();
    httpTesting.match(CART).forEach((r) => r.flush('', { status: 503, statusText: 'Service Unavailable' }));
    await settle(fixture);

    expect(text(fixture)).toContain('Your cart could not be loaded');
  });

  // The store loads the cart at login and the page loads it again when it opens: both requests get the answer
  async function openPage(answer: Cart): Promise<ComponentFixture<CartPage>> {
    const fixture = TestBed.createComponent(CartPage);
    fixture.autoDetectChanges();
    TestBed.tick();
    httpTesting.match(CART).forEach((request) => request.flush(answer));
    await settle(fixture);
    return fixture;
  }

  // The store sets the cart when the answer's promise resolves: let that happen, then let Angular render
  async function settle(fixture: ComponentFixture<CartPage>): Promise<void> {
    await new Promise((resolve) => setTimeout(resolve));
    await fixture.whenStable();
  }

  function rows(fixture: ComponentFixture<CartPage>): HTMLElement[] {
    return [...(fixture.nativeElement as HTMLElement).querySelectorAll('li')];
  }

  function button(fixture: ComponentFixture<CartPage>, label: string): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector(`button[aria-label="${label}"]`)!;
  }

  function text(fixture: ComponentFixture<CartPage>): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }
});

function cart(items: CartItem[]): Cart {
  const total = Math.round(items.reduce((sum, item) => sum + item.lineTotal, 0) * 100) / 100;
  return { customerId: 'alice-id', items, total };
}

function line(productId: number, name: string, unitPrice: number, quantity: number): CartItem {
  return { productId, name, unitPrice, quantity, lineTotal: Math.round(unitPrice * quantity * 100) / 100 };
}
