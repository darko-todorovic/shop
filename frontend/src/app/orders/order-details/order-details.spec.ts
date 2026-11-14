import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import Keycloak from 'keycloak-js';
import { routerProviders } from '../../app.config';
import { Order } from '../order';

const ORDERS = 'http://localhost:8080/api/orders';

// The order page through the app's router (its guard sees a logged-in fake Keycloak), with a fake backend
describe('OrderDetails', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        routerProviders,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Keycloak, useValue: { authenticated: true, realmAccess: { roles: ['customer'] } } },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('shows the order: status, lines, total, and "Pay now" while it waits for the payment', async () => {
    const harness = await openPage('/orders/5', order('PENDING_PAYMENT', 'https://checkout.stripe.com/c/pay/cs_1'));

    expect(text(harness)).toContain('Order 5');
    expect(text(harness)).toContain('Waiting for payment');
    expect(text(harness)).toContain('Uno');
    expect(text(harness)).toContain('2 × €9.99');
    expect(text(harness)).toContain('Total: €19.98');
    expect(payNow(harness)?.getAttribute('href')).toBe('https://checkout.stripe.com/c/pay/cs_1');
  });

  it('back from Stripe with a payment the shop has not heard about yet: "confirming"', async () => {
    const harness = await openPage(
      '/orders/5?payment=success',
      order('PENDING_PAYMENT', 'https://checkout.stripe.com/c/pay/cs_1'),
    );

    expect(text(harness)).toContain('The shop is confirming your payment');
  });

  it('back from Stripe with a confirmed payment: thanks, and nothing to pay', async () => {
    const harness = await openPage('/orders/5?payment=success', order('PAID', null));

    expect(text(harness)).toContain('Paid');
    expect(text(harness)).toContain('Thank you for your order');
    expect(payNow(harness)).toBeNull();
  });

  it('back from Stripe after cancelling: the order can still be paid', async () => {
    const harness = await openPage(
      '/orders/5?payment=cancelled',
      order('PENDING_PAYMENT', 'https://checkout.stripe.com/c/pay/cs_1'),
    );

    expect(text(harness)).toContain('The payment was cancelled');
    expect(payNow(harness)).not.toBeNull();
  });

  it("says when the order does not exist (or is someone else's)", async () => {
    const harness = await RouterTestingHarness.create('/orders/999');
    TestBed.tick();
    httpTesting.expectOne(`${ORDERS}/999`).flush({ detail: 'not found' }, { status: 404, statusText: 'Not Found' });
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('This order does not exist');
  });

  async function openPage(url: string, answer: Order): Promise<RouterTestingHarness> {
    const harness = await RouterTestingHarness.create(url);
    TestBed.tick();
    httpTesting.expectOne(`${ORDERS}/5`).flush(answer);
    await harness.fixture.whenStable();
    return harness;
  }

  function text(harness: RouterTestingHarness): string {
    return harness.routeNativeElement?.textContent ?? '';
  }

  function payNow(harness: RouterTestingHarness): HTMLAnchorElement | null {
    return [...harness.routeNativeElement!.querySelectorAll('a')].find(
      (a) => a.textContent?.trim() === 'Pay now',
    ) ?? null;
  }

  function order(status: Order['status'], checkoutUrl: string | null): Order {
    return {
      id: 5,
      status,
      total: 19.98,
      createdAt: '2026-11-14T10:00:00Z',
      items: [{ productId: 31, name: 'Uno', unitPrice: 9.99, quantity: 2, lineTotal: 19.98 }],
      checkoutUrl,
    };
  }
});
