import { CurrencyPipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { MatIconButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatSnackBar } from '@angular/material/snack-bar';
import { RouterLink } from '@angular/router';
import { CartStore } from '../cart-store';

// The cart page (/cart, logged-in customers only): change quantities, remove products
@Component({
  imports: [CurrencyPipe, MatIcon, MatIconButton, RouterLink],
  selector: 'app-cart-page',
  styleUrl: './cart-page.scss',
  templateUrl: './cart-page.html',
})
export class CartPage {
  protected readonly store = inject(CartStore);
  private readonly snackBar = inject(MatSnackBar);
  // While a change is on its way: the buttons are disabled, so a double click cannot send two changes
  protected readonly busy = signal(false);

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
}
