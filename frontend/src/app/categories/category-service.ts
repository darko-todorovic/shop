import { httpResource } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { environment } from '../../environments/environment';
import { Category } from './category';

// Talks to catalog's category API through the gateway
@Injectable({ providedIn: 'root' })
export class CategoryService {
  private readonly url = `${environment.apiUrl}/categories`;

  // All categories, sorted by name. Call it while a component is being created, like ProductService.search
  findAll() {
    return httpResource<Category[]>(() => this.url);
  }
}
