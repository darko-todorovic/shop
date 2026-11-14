import { HttpClient, httpResource } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { Page } from '../shared/page';
import { Order, OrderSummary } from './order';

// Talks to order-service's API through the gateway: checkout and the customer's own orders
@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiUrl}/orders`;

  // Checkout: places an order from the customer's cart (the cart is the input, so there is no body) and answers
  // 201 with the order and Stripe's payment page. The Idempotency-Key names this attempt: sent again with the same
  // key, order-service answers with the order it already placed instead of placing a second one
  checkout(idempotencyKey: string): Promise<Order> {
    return firstValueFrom(
      this.http.post<Order>(this.url, null, { headers: { 'Idempotency-Key': idempotencyKey } }),
    );
  }

  // A page of the customer's orders, newest first (order-service always sorts them that way), loaded again whenever
  // the page or size changes
  findMine(search: () => { page: number; size: number }) {
    return httpResource<Page<OrderSummary>>(() => ({
      url: this.url,
      params: { page: search().page, size: search().size },
    }));
  }

  // One of the customer's orders; someone else's order is a 404, like one that does not exist
  findById(id: () => number) {
    return httpResource<Order>(() => `${this.url}/${id()}`);
  }
}
