import { HttpClient, httpResource } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { Order } from './order';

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

  // One of the customer's orders; someone else's order is a 404, like one that does not exist
  findById(id: () => number) {
    return httpResource<Order>(() => `${this.url}/${id()}`);
  }
}
