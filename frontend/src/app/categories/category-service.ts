import { HttpClient, httpResource } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { Category } from './category';

// Talks to catalog's category API through the gateway
@Injectable({ providedIn: 'root' })
export class CategoryService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiUrl}/categories`;

  // All categories, sorted by name. Call it while a component is being created, like ProductService.search
  findAll() {
    return httpResource<Category[]>(() => this.url);
  }

  // The admin's changes. A category that still has products cannot be deleted: catalog answers 409
  create(name: string): Promise<Category> {
    return firstValueFrom(this.http.post<Category>(this.url, { name }));
  }

  rename(id: number, name: string): Promise<Category> {
    return firstValueFrom(this.http.put<Category>(`${this.url}/${id}`, { name }));
  }

  delete(id: number): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${this.url}/${id}`));
  }
}
