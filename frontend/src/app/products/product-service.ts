import { httpResource } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { environment } from '../../environments/environment';
import { Page } from '../shared/page';
import { Product } from './product';

// Talks to catalog's product API through the gateway. providedIn 'root': one instance for the whole app, created the
// first time a component asks for it
@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly url = `${environment.apiUrl}/products`;

  // The first page of products (catalog's default: 20, sorted by name), as a resource: it sends GET /api/products
  // and keeps the answer in signals (value, isLoading, error). Call it while a component is being created: the
  // request belongs to that component and is cancelled when the component goes away
  search() {
    return httpResource<Page<Product>>(() => this.url);
  }
}
