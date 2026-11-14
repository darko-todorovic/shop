import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Page } from '../../shared/page';
import { Product } from '../product';
import { ProductList } from './product-list';

// The page with a fake backend: provideHttpClientTesting() keeps every request, and the test answers it with
// HttpTestingController
describe('ProductList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ProductList],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  // Fails the test if the page sent a request the test did not expect
  afterEach(() => httpTesting.verify());

  it('asks the gateway for the products and shows "loading" until the answer comes', () => {
    const fixture = openPage();

    const request = httpTesting.expectOne('http://localhost:8080/api/products');
    expect(request.request.method).toBe('GET');
    expect(text(fixture)).toContain('Loading products…');
  });

  it('shows each product as a card: name, category, price, and whether it is out of stock', async () => {
    const fixture = openPage();

    httpTesting
      .expectOne('http://localhost:8080/api/products')
      .flush(page([product(1, 'Clean Code', 39.9, 25), product(7, 'Refactoring', 47, 0)]));
    await fixture.whenStable();

    const cards = (fixture.nativeElement as HTMLElement).querySelectorAll('mat-card');
    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('Clean Code');
    expect(cards[0].textContent).toContain('Books');
    expect(cards[0].textContent).toContain('€39.90');
    expect(cards[0].textContent).not.toContain('Out of stock');
    expect(cards[1].textContent).toContain('Out of stock');
  });

  it('says so when the products cannot be loaded', async () => {
    const fixture = openPage();

    httpTesting
      .expectOne('http://localhost:8080/api/products')
      .flush('', { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();

    expect(text(fixture)).toContain('The products could not be loaded');
    expect(text(fixture)).not.toContain('Loading products…');
  });

  // Creates the page, and lets Angular render it once, which also sends the request
  function openPage(): ComponentFixture<ProductList> {
    const fixture = TestBed.createComponent(ProductList);
    TestBed.tick();
    return fixture;
  }

  function text(fixture: ComponentFixture<ProductList>): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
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

  function page(products: Product[]): Page<Product> {
    return {
      content: products,
      page: { size: 20, number: 0, totalElements: products.length, totalPages: 1 },
    };
  }
});
