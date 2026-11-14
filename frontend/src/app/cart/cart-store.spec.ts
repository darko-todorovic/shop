import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { fakeAuth, FakeAuth } from '../../testing/fake-auth';
import { AuthService } from '../auth/auth-service';
import { Cart } from './cart';
import { CartStore } from './cart-store';

const CART = 'http://localhost:8080/api/cart';

describe('CartStore', () => {
  let auth: FakeAuth;
  let httpTesting: HttpTestingController;
  let store: CartStore;

  beforeEach(() => {
    auth = fakeAuth();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AuthService, useValue: auth }],
    });
    httpTesting = TestBed.inject(HttpTestingController);
    store = TestBed.inject(CartStore);
  });

  afterEach(() => httpTesting.verify());

  it('loads the cart at login, and forgets it at logout', async () => {
    TestBed.tick();
    httpTesting.expectNone(CART);

    await logIn(cart([line(1, 2), line(7, 3)]));
    expect(store.count()).toBe(5);

    auth.loggedIn.set(false);
    TestBed.tick();
    expect(store.cart()).toBeUndefined();
    expect(store.count()).toBe(0);
  });

  it('add: one piece of a new product, one more of a product already in the cart', async () => {
    await logIn(cart([line(7, 2)]));

    const addingMore = store.add(7);
    const request = httpTesting.expectOne(`${CART}/items/7`);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ quantity: 3 });
    request.flush(cart([line(7, 3)]));
    await addingMore;
    expect(store.count()).toBe(3);

    const addingNew = store.add(9);
    httpTesting.expectOne(`${CART}/items/9`).flush(cart([line(7, 3), line(9, 1)]));
    await addingNew;
    expect(store.count()).toBe(4);
  });

  it('a change that fails leaves the cart as it was, and the caller hears about it', async () => {
    await logIn(cart([line(7, 2)]));

    const changing = store.setQuantity(7, 5);
    httpTesting.expectOne(`${CART}/items/7`).flush('', { status: 503, statusText: 'Service Unavailable' });

    await expect(changing).rejects.toBeTruthy();
    expect(store.count()).toBe(2);
  });

  it('reports a cart that could not be loaded', async () => {
    auth.loggedIn.set(true);
    TestBed.tick();
    httpTesting.expectOne(CART).flush('', { status: 503, statusText: 'Service Unavailable' });

    await vi.waitFor(() => expect(store.loadFailed()).toBe(true));
    expect(store.cart()).toBeUndefined();
  });

  // The login starts the store's effect, which loads the cart
  async function logIn(answer: Cart): Promise<void> {
    auth.loggedIn.set(true);
    TestBed.tick();
    httpTesting.expectOne(CART).flush(answer);
    await vi.waitFor(() => expect(store.cart()).toBeDefined());
  }
});

function cart(items: Cart['items']): Cart {
  return { customerId: 'alice-id', items, total: items.reduce((sum, item) => sum + item.lineTotal, 0) };
}

function line(productId: number, quantity: number): Cart['items'][number] {
  return { productId, name: `Product ${productId}`, unitPrice: 10, quantity, lineTotal: 10 * quantity };
}
