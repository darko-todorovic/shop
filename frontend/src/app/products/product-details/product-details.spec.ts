import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { routerProviders } from '../../app.config';
import { Product } from '../product';

const PRODUCTS = 'http://localhost:8080/api/products';

// The details page, opened through the app's router (the :id in the URL reaches the page's input), with a fake
// backend
describe('ProductDetails', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [routerProviders, provideHttpClient(), provideHttpClientTesting()],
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
