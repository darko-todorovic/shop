import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import Keycloak from 'keycloak-js';
import { routerProviders } from '../../app.config';
import { Category } from '../../categories/category';
import { Product } from '../../products/product';

const PRODUCTS = 'http://localhost:8080/api/products';
const CATEGORIES = 'http://localhost:8080/api/categories';

// The product form through the app's router (its admin guard sees a fake Keycloak with bob's role), with a fake
// backend
describe('ProductForm', () => {
  let httpTesting: HttpTestingController;
  let harness: RouterTestingHarness;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        routerProviders,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Keycloak, useValue: { authenticated: true, realmAccess: { roles: ['admin'] } } },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  // The list page the form returns to loads its products: answered, so verify() only sees unexpected requests
  afterEach(() => {
    httpTesting.match((request) => request.url === PRODUCTS && request.method === 'GET');
    httpTesting.verify();
  });

  it('does not send a new product that breaks the rules, and shows what is wrong', async () => {
    await openPage('/admin/products/new');

    save();
    await harness.fixture.whenStable();

    expect(text()).toContain('Enter a name');
    expect(text()).toContain('Enter a price');
    expect(text()).toContain('Choose a category');
    httpTesting.expectNone({ method: 'POST', url: PRODUCTS });
  });

  it('creates a product and goes back to the list', async () => {
    await openPage('/admin/products/new');

    type('input[matInput]:not([type])', '  Go board  ');
    type('textarea', 'Wooden, 19x19');
    type('input[type="number"][step="0.01"]', '79.5');
    type('input[type="number"][step="1"]', '4');
    await choose('Games');
    save();

    const request = httpTesting.expectOne({ method: 'POST', url: PRODUCTS });
    expect(request.request.body).toEqual({
      name: 'Go board',
      description: 'Wooden, 19x19',
      price: 79.5,
      stock: 4,
      categoryId: 3,
    });
    request.flush(product(99, 'Go board'), { status: 201, statusText: 'Created' });
    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe('/admin/products'));
  });

  it("fills in the product's values, and saves the change with PUT", async () => {
    await openPage('/admin/products/7', product(7, 'Uno'));
    const name = harness.routeNativeElement!.querySelector<HTMLInputElement>('input[matInput]:not([type])')!;
    expect(name.value).toBe('Uno');

    type('input[type="number"][step="0.01"]', '11.5');
    save();

    const request = httpTesting.expectOne({ method: 'PUT', url: `${PRODUCTS}/7` });
    expect(request.request.body).toEqual({
      name: 'Uno',
      description: 'About Uno',
      price: 11.5,
      stock: 5,
      categoryId: 3,
    });
  });

  it("shows the fields catalog refused", async () => {
    await openPage('/admin/products/7', product(7, 'Uno'));

    save();
    httpTesting.expectOne({ method: 'PUT', url: `${PRODUCTS}/7` }).flush(
      { detail: 'The request contains invalid fields', errors: [{ field: 'price', message: 'must be at most 99999999.99' }] },
      { status: 400, statusText: 'Bad Request' },
    );

    await vi.waitFor(() => expect(text()).toContain('catalog refused: price must be at most 99999999.99'));
  });

  // Opens the URL; answers the categories, and the product when it is an edit
  async function openPage(url: string, existing?: Product): Promise<void> {
    harness = await RouterTestingHarness.create(url);
    TestBed.tick();
    httpTesting.expectOne(CATEGORIES).flush(categories());
    if (existing) {
      httpTesting.expectOne(`${PRODUCTS}/${existing.id}`).flush(existing);
    }
    await harness.fixture.whenStable();
  }

  function type(selector: string, value: string): void {
    const field = harness.routeNativeElement!.querySelector<HTMLInputElement>(selector)!;
    field.value = value;
    field.dispatchEvent(new Event('input'));
  }

  async function choose(category: string): Promise<void> {
    harness.routeNativeElement!.querySelector<HTMLElement>('.mat-mdc-select-trigger')!.click();
    await harness.fixture.whenStable();
    [...document.querySelectorAll<HTMLElement>('mat-option')]
      .find((option) => option.textContent?.trim() === category)!
      .click();
    await harness.fixture.whenStable();
  }

  function save(): void {
    [...harness.routeNativeElement!.querySelectorAll('button')]
      .find((b) => b.textContent?.trim() === 'Save')!
      .click();
  }

  function text(): string {
    return harness.routeNativeElement?.textContent ?? '';
  }

  function categories(): Category[] {
    return [
      { id: 1, name: 'Books' },
      { id: 3, name: 'Games' },
    ];
  }

  function product(id: number, name: string): Product {
    return {
      id,
      name,
      description: `About ${name}`,
      price: 9.99,
      stock: 5,
      category: { id: 3, name: 'Games' },
      createdAt: '2026-01-01T00:00:00Z',
    };
  }
});
