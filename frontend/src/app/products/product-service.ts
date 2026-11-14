import { HttpClient, httpResource } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { Page } from '../shared/page';
import { Product } from './product';

// Which products to load: the page number (counts from 0, like catalog's API), how many per page, and optionally
// only one category and/or only names containing a text
export interface ProductSearch {
  page: number;
  size: number;
  categoryId?: number;
  q?: string;
}

// What an admin sends to create or replace a product (catalog's ProductRequest)
export interface ProductRequest {
  name: string;
  description: string | null;
  price: number;
  stock: number;
  categoryId: number;
}

// Talks to catalog's product API through the gateway. providedIn 'root': one instance for the whole app, created the
// first time a component asks for it
@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiUrl}/products`;

  // A page of products (sorted by name, catalog's default), as a resource: it sends GET /api/products?page=..&size=..
  // and keeps the answer in signals (value, isLoading, error). `search` is a function that reads signals: whenever one
  // of them changes, the resource sends a new request. Call it while a component is being created: the requests
  // belong to that component and are cancelled when the component goes away
  search(search: () => ProductSearch) {
    return httpResource<Page<Product>>(() => {
      const { page, size, categoryId, q } = search();
      // Only the filters that are set: catalog treats a missing one as "any"
      const params: Record<string, string | number> = { page, size };
      if (categoryId !== undefined) {
        params['categoryId'] = categoryId;
      }
      if (q) {
        params['q'] = q;
      }
      return { url: this.url, params };
    });
  }

  // One product, loaded again whenever the id changes. A product that does not exist fails with 404. No id (a new
  // product in the admin form): no request, the resource stays empty
  findById(id: () => number | undefined) {
    return httpResource<Product>(() => {
      const productId = id();
      return productId === undefined ? undefined : `${this.url}/${productId}`;
    });
  }

  // The admin's changes (catalog checks the admin role in the token). Promises: one request each, when called
  create(product: ProductRequest): Promise<Product> {
    return firstValueFrom(this.http.post<Product>(this.url, product));
  }

  update(id: number, product: ProductRequest): Promise<Product> {
    return firstValueFrom(this.http.put<Product>(`${this.url}/${id}`, product));
  }

  delete(id: number): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${this.url}/${id}`));
  }
}
