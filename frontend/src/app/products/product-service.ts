import { httpResource } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { environment } from '../../environments/environment';
import { Page } from '../shared/page';
import { Product } from './product';

// Which products to load: the page number (counts from 0, like catalog's API) and how many per page
export interface ProductSearch {
  page: number;
  size: number;
}

// Talks to catalog's product API through the gateway. providedIn 'root': one instance for the whole app, created the
// first time a component asks for it
@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly url = `${environment.apiUrl}/products`;

  // A page of products (sorted by name, catalog's default), as a resource: it sends GET /api/products?page=..&size=..
  // and keeps the answer in signals (value, isLoading, error). `search` is a function that reads signals: whenever one
  // of them changes, the resource sends a new request. Call it while a component is being created: the requests
  // belong to that component and are cancelled when the component goes away
  search(search: () => ProductSearch) {
    return httpResource<Page<Product>>(() => ({
      url: this.url,
      params: { page: search().page, size: search().size },
    }));
  }
}
