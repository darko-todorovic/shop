import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import Keycloak from 'keycloak-js';
import { routerProviders } from '../../app.config';
import { Page } from '../../shared/page';
import { OrderSummary } from '../order';

const ORDERS = 'http://localhost:8080/api/orders';

// "My orders" through the app's router (its guard sees a logged-in fake Keycloak), with a fake backend
describe('OrderList', () => {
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

  it('shows a row per order: a link to it, its status and total', async () => {
    const harness = await openPage('/orders');
    httpTesting
      .expectOne(`${ORDERS}?page=0&size=10`)
      .flush(page([summary(14, 'PAID', 39.9), summary(12, 'CANCELLED', 9.99)], 2));
    await harness.fixture.whenStable();

    const rows = harness.routeNativeElement!.querySelectorAll('tr.mat-mdc-row');
    expect(rows.length).toBe(2);
    expect(rows[0].querySelector('a')?.getAttribute('href')).toBe('/orders/14');
    expect(rows[0].textContent).toContain('Paid');
    expect(rows[0].textContent).toContain('€39.90');
    expect(rows[1].textContent).toContain('Cancelled');
  });

  it('says when there are no orders yet', async () => {
    const harness = await openPage('/orders');
    httpTesting.expectOne(`${ORDERS}?page=0&size=10`).flush(page([], 0));
    await harness.fixture.whenStable();

    expect(harness.routeNativeElement!.textContent).toContain('You have no orders yet');
  });

  it('the paginator puts the chosen page in the URL, which loads it', async () => {
    const harness = await openPage('/orders');
    httpTesting.expectOne(`${ORDERS}?page=0&size=10`).flush(page([summary(14, 'PAID', 39.9)], 25));
    await harness.fixture.whenStable();

    harness.routeNativeElement!.querySelector<HTMLButtonElement>('button[aria-label="Next page"]')!.click();

    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe('/orders?page=1&size=10'));
    TestBed.tick();
    httpTesting.expectOne(`${ORDERS}?page=1&size=10`);
  });

  async function openPage(url: string): Promise<RouterTestingHarness> {
    const harness = await RouterTestingHarness.create(url);
    TestBed.tick();
    return harness;
  }

  function summary(id: number, status: OrderSummary['status'], total: number): OrderSummary {
    return { id, status, total, createdAt: '2026-11-14T10:00:00Z' };
  }

  function page(orders: OrderSummary[], totalElements: number): Page<OrderSummary> {
    return {
      content: orders,
      page: { size: 10, number: 0, totalElements, totalPages: Math.ceil(totalElements / 10) },
    };
  }
});
