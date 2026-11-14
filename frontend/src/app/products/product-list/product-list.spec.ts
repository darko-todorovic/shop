import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routerProviders } from '../../app.config';
import { Category } from '../../categories/category';
import { Page } from '../../shared/page';
import { Product } from '../product';

const PRODUCTS = 'http://localhost:8080/api/products';
const CATEGORIES = 'http://localhost:8080/api/categories';

// The page as the app opens it: the app's own router (its routes and settings, so the URL really reaches the
// inputs), and a fake backend: provideHttpClientTesting() keeps every request, and the test answers it with
// HttpTestingController
describe('ProductList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [routerProviders, provideHttpClient(), provideHttpClientTesting()],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  // Fails the test if the page sent a request the test did not expect
  afterEach(() => httpTesting.verify());

  it('loads the first 12 products, and shows "loading" until the answer comes', async () => {
    const harness = await openPage('/products');

    const request = httpTesting.expectOne(`${PRODUCTS}?page=0&size=12`);
    expect(request.request.method).toBe('GET');
    expect(text(harness)).toContain('Loading products…');
  });

  it('shows each product as a card: name, category, price, and whether it is out of stock', async () => {
    const harness = await openPage('/products');

    httpTesting
      .expectOne(`${PRODUCTS}?page=0&size=12`)
      .flush(page([product(1, 'Clean Code', 39.9, 25), product(7, 'Refactoring', 47, 0)]));
    await harness.fixture.whenStable();

    const cards = harness.routeNativeElement!.querySelectorAll('mat-card');
    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('Clean Code');
    expect(cards[0].textContent).toContain('Books');
    expect(cards[0].textContent).toContain('€39.90');
    expect(cards[0].textContent).not.toContain('Out of stock');
    expect(cards[0].querySelector('a')?.getAttribute('href')).toBe('/products/1');
    expect(cards[1].textContent).toContain('Out of stock');
  });

  it('says so when the products cannot be loaded', async () => {
    const harness = await openPage('/products');

    httpTesting
      .expectOne(`${PRODUCTS}?page=0&size=12`)
      .flush('', { status: 503, statusText: 'Service Unavailable' });
    await harness.fixture.whenStable();

    expect(text(harness)).toContain('The products could not be loaded');
    expect(text(harness)).not.toContain('Loading products…');
  });

  it('loads the page and size from the URL, and the paginator shows where that page is', async () => {
    const harness = await openPage('/products?page=2&size=12');

    httpTesting
      .expectOne(`${PRODUCTS}?page=2&size=12`)
      .flush(page([product(1, 'Clean Code', 39.9, 25)], { number: 2, size: 12, totalElements: 30 }));
    await harness.fixture.whenStable();

    expect(rangeLabel(harness)).toBe('25 – 30 of 30');
  });

  it('loads the first page when the page in the URL is not a number', async () => {
    await openPage('/products?page=abc');

    httpTesting.expectOne(`${PRODUCTS}?page=0&size=12`);
  });

  it('the paginator puts the chosen page in the URL, which loads it', async () => {
    const harness = await openPage('/products');
    httpTesting
      .expectOne(`${PRODUCTS}?page=0&size=12`)
      .flush(page([product(1, 'Clean Code', 39.9, 25)], { number: 0, size: 12, totalElements: 30 }));
    await harness.fixture.whenStable();
    expect(rangeLabel(harness)).toBe('1 – 12 of 30');

    harness.routeNativeElement!.querySelector<HTMLButtonElement>('button[aria-label="Next page"]')!.click();

    await urlBecomes('/products?page=1&size=12');
    httpTesting.expectOne(`${PRODUCTS}?page=1&size=12`);
  });

  it("sends the URL's category and search text to catalog", async () => {
    await openPage('/products?categoryId=3&q=uno');

    httpTesting.expectOne(`${PRODUCTS}?page=0&size=12&categoryId=3&q=uno`);
  });

  it('choosing a category puts it in the URL and starts again on the first page', async () => {
    const harness = await openPage('/products?page=2');
    httpTesting.expectOne(`${PRODUCTS}?page=2&size=12`).flush(page([]));
    await harness.fixture.whenStable();

    harness.routeNativeElement!.querySelector<HTMLElement>('.mat-mdc-select-trigger')!.click();
    await harness.fixture.whenStable();
    const games = [...document.querySelectorAll<HTMLElement>('mat-option')].find(
      (option) => option.textContent?.trim() === 'Games',
    );
    games!.click();

    await urlBecomes('/products?categoryId=3');
    httpTesting.expectOne(`${PRODUCTS}?page=0&size=12&categoryId=3`);
  });

  it('searching puts the trimmed text in the URL, keeps the category and starts on the first page', async () => {
    const harness = await openPage('/products?categoryId=3&page=1');
    httpTesting.expectOne(`${PRODUCTS}?page=1&size=12&categoryId=3`).flush(page([]));
    await harness.fixture.whenStable();

    const box = harness.routeNativeElement!.querySelector<HTMLInputElement>('input[matInput]')!;
    box.value = '  chess ';
    box.dispatchEvent(new Event('input'));
    harness.routeNativeElement!.querySelector<HTMLButtonElement>('button[aria-label="Search"]')!.click();

    await urlBecomes('/products?categoryId=3&q=chess');
    httpTesting.expectOne(`${PRODUCTS}?page=0&size=12&categoryId=3&q=chess`);
  });

  it('"clear" removes the search text from the URL and from the box', async () => {
    const harness = await openPage('/products?q=chess');
    httpTesting.expectOne(`${PRODUCTS}?page=0&size=12&q=chess`).flush(page([]));
    await harness.fixture.whenStable();
    const box = harness.routeNativeElement!.querySelector<HTMLInputElement>('input[matInput]')!;
    expect(box.value).toBe('chess');

    harness.routeNativeElement!.querySelector<HTMLButtonElement>('button[aria-label="Clear the search"]')!.click();

    await urlBecomes('/products');
    httpTesting.expectOne(`${PRODUCTS}?page=0&size=12`).flush(page([]));
    await harness.fixture.whenStable();
    expect(box.value).toBe('');
  });

  // Opens the URL like the browser would, and lets Angular render the page, which also sends its requests. The
  // categories (for the filter) are answered here; the products are left to each test
  async function openPage(url: string): Promise<RouterTestingHarness> {
    const harness = await RouterTestingHarness.create(url);
    TestBed.tick();
    httpTesting.expectOne(CATEGORIES).flush(categories());
    return harness;
  }

  // The router navigates asynchronously; then Angular renders, which sends the new request
  async function urlBecomes(url: string): Promise<void> {
    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe(url));
    TestBed.tick();
  }

  function text(harness: RouterTestingHarness): string {
    return harness.routeNativeElement?.textContent ?? '';
  }

  // The paginator's "1 – 12 of 30"
  function rangeLabel(harness: RouterTestingHarness): string | undefined {
    return harness.routeNativeElement
      ?.querySelector('.mat-mdc-paginator-range-label')
      ?.textContent?.trim();
  }

  function categories(): Category[] {
    return [
      { id: 1, name: 'Books' },
      { id: 3, name: 'Games' },
    ];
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

  function page(
    products: Product[],
    position = { number: 0, size: 12, totalElements: products.length },
  ): Page<Product> {
    return {
      content: products,
      page: { ...position, totalPages: Math.ceil(position.totalElements / position.size) },
    };
  }
});
