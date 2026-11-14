import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, computed, effect, inject, InjectionToken, input, numberAttribute } from '@angular/core';
import { MatAnchor } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { hasStatus } from '../../shared/http-errors';
import { statusLabel } from '../order';
import { OrderService } from '../order-service';

// How long the order page waits before asking for the status again. A token, so tests can make it short
export const STATUS_REFRESH_INTERVAL = new InjectionToken<number>('STATUS_REFRESH_INTERVAL', {
  factory: () => 3000,
});

// One of the customer's orders (/orders/5). Stripe also sends the customer back here after the payment page:
// ?payment=success or ?payment=cancelled
@Component({
  imports: [CurrencyPipe, DatePipe, MatAnchor, RouterLink],
  selector: 'app-order-details',
  styleUrl: './order-details.scss',
  templateUrl: './order-details.html',
})
export class OrderDetails {
  readonly id = input.required({ transform: numberAttribute });
  readonly payment = input<string>();

  protected readonly order = inject(OrderService).findById(() => this.id());
  protected readonly notFound = computed(() => hasStatus(this.order.error(), 404));
  protected readonly statusLabel = statusLabel;
  // Eventual consistency, visible: right after Stripe's page, the order may still wait for the webhook to travel
  // through payment-service, Kafka and order-service
  protected readonly waitingForConfirmation = computed(
    () =>
      this.payment() === 'success' &&
      this.order.hasValue() &&
      this.order.value().status === 'PENDING_PAYMENT',
  );

  constructor() {
    const interval = inject(STATUS_REFRESH_INTERVAL);
    // While it waits: ask again after a moment. reload() keeps showing the current order while it loads; its answer
    // is a new value, which runs this effect again, until the status is no longer PENDING_PAYMENT. onCleanup stops
    // the timer when the effect runs again or the page closes
    effect((onCleanup) => {
      if (this.waitingForConfirmation()) {
        this.order.value(); // run again after every answer, even one with the same status
        const timer = setTimeout(() => this.order.reload(), interval);
        onCleanup(() => clearTimeout(timer));
      }
    });
  }
}
