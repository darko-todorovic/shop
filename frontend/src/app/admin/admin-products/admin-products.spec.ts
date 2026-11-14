import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import Keycloak from 'keycloak-js';
import { routerProviders } from '../../app.config';
import { Product } from '../../products/product';

const PRODUCTS = 'http://localhost:8080/api/products';

describe('AdminProducts', () => {
  let httpTesting: HttpTestingController;
  let roles: string[];

  beforeEach(() => {
    roles = ['admin'];
    TestBed.configureTestingModule({
      providers: [
        routerProviders,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Keycloak, useFactory: () => ({ authenticated: true, realmAccess: { roles } }) },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    httpTesting.verify();
  });

  it('lists the products with a link to change each one', async () => {
    const harness = await openPage();

    const rows = harness.routeNativeElement!.querySelectorAll('tr.mat-mdc-row');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Clean Code');
    expect(rows[0].textContent).toContain('€39.90');
    expect(rows[0].querySelector('a[aria-label="Edit Clean Code"]')?.getAttribute('href')).toBe('/admin/products/1');
  });

  it('deletes a product after the admin says yes, then loads the list again', async () => {
    const harness = await openPage();
    vi.spyOn(window, 'confirm').mockReturnValue(true);

    deleteButton(harness, 'Uno').click();
    httpTesting.expectOne({ method: 'DELETE', url: `${PRODUCTS}/31` }).flush(null, { status: 204, statusText: 'No Content' });

    await vi.waitFor(() => httpTesting.expectOne(`${PRODUCTS}?page=0&size=20`));
  });

  it('deletes nothing when the admin says no', async () => {
    const harness = await openPage();
    vi.spyOn(window, 'confirm').mockReturnValue(false);

    deleteButton(harness, 'Uno').click();

    httpTesting.expectNone({ method: 'DELETE', url: `${PRODUCTS}/31` });
  });

  it('a customer is sent to the product list instead', async () => {
    roles = ['customer'];

    await RouterTestingHarness.create('/admin/products');

    expect(TestBed.inject(Router).url).toBe('/products');
    httpTesting.match(() => true); // the product list's own requests
  });

  async function openPage(): Promise<RouterTestingHarness> {
    const harness = await RouterTestingHarness.create('/admin/products');
    TestBed.tick();
    httpTesting.expectOne(`${PRODUCTS}?page=0&size=20`).flush({
      content: [product(1, 'Clean Code', 39.9), product(31, 'Uno', 9.99)],
      page: { size: 20, number: 0, totalElements: 2, totalPages: 1 },
    });
    await harness.fixture.whenStable();
    return harness;
  }

  function deleteButton(harness: RouterTestingHarness, name: string): HTMLButtonElement {
    return harness.routeNativeElement!.querySelector(`button[aria-label="Delete ${name}"]`)!;
  }

  function product(id: number, name: string, price: number): Product {
    return {
      id,
      name,
      description: null,
      price,
      stock: 5,
      category: { id: 1, name: 'Books' },
      createdAt: '2026-01-01T00:00:00Z',
    };
  }
});
