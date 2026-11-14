import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, computed, inject, input, numberAttribute } from '@angular/core';
import { MatAnchor } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { hasStatus } from '../../shared/http-errors';
import { statusLabel } from '../order';
import { OrderService } from '../order-service';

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
}
