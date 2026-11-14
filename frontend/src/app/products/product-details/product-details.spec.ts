import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { fakeAuth, FakeAuth } from '../../../testing/fake-auth';
import { routerProviders } from '../../app.config';
import { AuthService } from '../../auth/auth-service';
import { Product } from '../product';

const PRODUCTS = 'http://localhost:8080/api/products';
const CART = 'http://localhost:8080/api/cart';

// The details page, opened through the app's router (the :id in the URL reaches the page's input), with a fake
// backend and a fake user (logged out unless a test logs in)
describe('ProductDetails', () => {
  let httpTesting: HttpTestingController;
  let auth: FakeAuth;

  beforeEach(() => {
    auth = fakeAuth();
    TestBed.configureTestingModule({
      providers: [
        routerProviders,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('loads the product in the URL and shows it, with how many are left when only a few are', async () => {
    const harness = await openPage('/products/7');

    httpTesting.expectOne(`${PRODUCTS}/7`).flush(product(7, 'Refactoring', 47, 3));
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('Refactoring');
    expect(text(harness)).toContain('Books');
    expect(text(harness)).toContain('€47.00');
    expect(text(harness)).toContain('Only 3 left');
  });

  it('says when the product is out of stock', async () => {
    const harness = await openPage('/products/7');

    httpTesting.expectOne(`${PRODUCTS}/7`).flush(product(7, 'Refactoring', 47, 0));
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('Out of stock');
  });

  it('says when the product does not exist', async () => {
    const harness = await openPage('/products/999');

    httpTesting
      .expectOne(`${PRODUCTS}/999`)
      .flush({ status: 404, detail: 'Product 999 not found' }, { status: 404, statusText: 'Not Found' });
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('This product does not exist');
    expect(text(harness)).not.toContain('could not be loaded');
  });

  it('says when the product could not be loaded for another reason', async () => {
    const harness = await openPage('/products/7');

    httpTesting.expectOne(`${PRODUCTS}/7`).flush('', { status: 503, statusText: 'Service Unavailable' });
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('The product could not be loaded');
  });

  it('asks a visitor to log in first, and to come back to this product', async () => {
    const harness = await openPage('/products/7');
    httpTesting.expectOne(`${PRODUCTS}/7`).flush(product(7, 'Refactoring', 47, 3));
    await harness.fixture.whenStable();

    button(harness, 'Log in to buy').click();

    expect(auth.login).toHaveBeenCalledWith('/products/7');
    httpTesting.expectNone(`${CART}/items/7`);
  });

  it('adds one more to the cart, and shows how many are in it', async () => {
    auth.loggedIn.set(true);
    const harness = await openPage('/products/7');
    httpTesting.expectOne(`${PRODUCTS}/7`).flush(product(7, 'Refactoring', 47, 3));
    httpTesting.expectOne(CART).flush(cartWith(7, 1));
    await harness.fixture.whenStable();
    expect(text(harness)).toContain('1 in your cart');

    button(harness, 'Add to cart').click();
    const request = httpTesting.expectOne(`${CART}/items/7`);
    expect(request.request.body).toEqual({ quantity: 2 });
    request.flush(cartWith(7, 2));
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('2 in your cart');
  });

  it('cannot add a product that is out of stock', async () => {
    const harness = await openPage('/products/7');
    httpTesting.expectOne(`${PRODUCTS}/7`).flush(product(7, 'Refactoring', 47, 0));
    await harness.fixture.whenStable();

    expect(button(harness, 'Log in to buy').disabled).toBe(true);
  });

  function button(harness: RouterTestingHarness, label: string): HTMLButtonElement {
    return [...harness.routeNativeElement!.querySelectorAll('button')].find(
      (b) => b.textContent?.trim() === label,
    )!;
  }

  function cartWith(productId: number, quantity: number) {
    return {
      customerId: 'alice-id',
      items: [{ productId, name: 'Refactoring', unitPrice: 47, quantity, lineTotal: 47 * quantity }],
      total: 47 * quantity,
    };
  }

  async function openPage(url: string): Promise<RouterTestingHarness> {
    const harness = await RouterTestingHarness.create(url);
    TestBed.tick();
    return harness;
  }

  function text(harness: RouterTestingHarness): string {
    return harness.routeNativeElement?.textContent ?? '';
  }

  function product(id: number, name: string, price: number, stock: number): Product {
    return {
      id,
      name,
      description: `About ${name}`,
      price,
      stock,
      category: { id: 1, name: 'Books' },
      createdAt: '2026-01-01T00:00:00Z',
    };
  }
});
