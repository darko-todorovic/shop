import { CurrencyPipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatSnackBar } from '@angular/material/snack-bar';
import { RouterLink } from '@angular/router';
import { OrderService } from '../../orders/order-service';
import { BrowserLocation } from '../../shared/browser-location';
import { hasStatus, problemDetail } from '../../shared/http-errors';
import { Cart } from '../cart';
import { CartStore } from '../cart-store';

// What order-service's 409 lists when catalog does not have enough of some products
interface Shortage {
  productId: number;
  requested: number;
  available: number;
}

// The cart page (/cart, logged-in customers only): change quantities, remove products, check out
@Component({
  imports: [CurrencyPipe, MatButton, MatIcon, MatIconButton, RouterLink],
  selector: 'app-cart-page',
  styleUrl: './cart-page.scss',
  templateUrl: './cart-page.html',
})
export class CartPage {
  protected readonly store = inject(CartStore);
  private readonly orders = inject(OrderService);
  private readonly location = inject(BrowserLocation);
  private readonly snackBar = inject(MatSnackBar);
  // While a change or the checkout is on its way: the buttons are disabled, so a double click cannot send it twice
  protected readonly busy = signal(false);
  protected readonly checkoutError = signal<string | undefined>(undefined);
  // The key of a checkout that got no answer at all: it may have been placed, so the next try sends the same key
  // and gets that order back. Any answer (even an error) means the attempt is over, and the next one gets a new key
  private unansweredKey: string | undefined;

  constructor() {
    // Prices may have changed since the login
    this.store.load();
  }

  protected async setQuantity(productId: number, quantity: number): Promise<void> {
    this.busy.set(true);
    try {
      await this.store.setQuantity(productId, quantity);
    } catch {
      this.snackBar.open('The cart could not be changed. Please try again.', 'OK', { duration: 5000 });
    } finally {
      this.busy.set(false);
    }
  }

  protected async checkout(cart: Cart): Promise<void> {
    this.busy.set(true);
    this.checkoutError.set(undefined);
    const key = this.unansweredKey ?? crypto.randomUUID();
    try {
      const order = await this.orders.checkout(key);
      // Leave the shop for Stripe's payment page. Stripe sends the browser back to /orders/{id} afterwards
      // (the return addresses are in config-repo/payment-service-dev.properties)
      this.location.assign(order.checkoutUrl!);
    } catch (error) {
      this.unansweredKey = hasStatus(error, 0) ? key : undefined;
      this.checkoutError.set(this.explain(error, cart));
      this.busy.set(false);
    }
  }

  private explain(error: unknown, cart: Cart): string {
    if (hasStatus(error, 0)) {
      return 'The shop did not answer. Please try again: you will not get a second order.';
    }
    if (hasStatus(error, 409)) {
      const shortages = (error as { error?: { shortages?: Shortage[] } }).error?.shortages;
      if (shortages?.length) {
        const names = shortages.map((shortage) => {
          const name = cart.items.find((item) => item.productId === shortage.productId)?.name;
          return `${name ?? 'product ' + shortage.productId} (${shortage.available} left)`;
        });
        return `Not enough in stock: ${names.join(', ')}. Please change the quantities.`;
      }
      // An empty cart, or a checkout that is still in progress or was abandoned
      return problemDetail(error) ?? 'The order could not be placed.';
    }
    if (hasStatus(error, 503)) {
      return 'Checkout is not available right now. Please try again in a moment.';
    }
    return 'The order could not be placed. Please try again.';
  }
}
