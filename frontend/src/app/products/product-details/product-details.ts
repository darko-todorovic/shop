import { CurrencyPipe } from '@angular/common';
import { Component, computed, inject, input, numberAttribute, signal } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../auth/auth-service';
import { CartStore } from '../../cart/cart-store';
import { hasStatus } from '../../shared/http-errors';
import { ProductService } from '../product-service';

// The product details page (/products/7), with "Add to cart"
@Component({
  imports: [CurrencyPipe, MatButton, MatCardModule, RouterLink],
  selector: 'app-product-details',
  styleUrl: './product-details.scss',
  templateUrl: './product-details.html',
})
export class ProductDetails {
  // The :id from the route's path. required: the route always has one
  readonly id = input.required({ transform: numberAttribute });

  protected readonly product = inject(ProductService).findById(() => this.id());
  // computed: recalculated only when the resource's error changes
  protected readonly notFound = computed(() => hasStatus(this.product.error(), 404));

  protected readonly auth = inject(AuthService);
  private readonly cart = inject(CartStore);
  private readonly snackBar = inject(MatSnackBar);
  private readonly router = inject(Router);
  // How many of this product are in the cart: the store's state, shared with the toolbar and the cart page
  protected readonly inCart = computed(
    () => this.cart.cart()?.items.find((item) => item.productId === this.id())?.quantity ?? 0,
  );
  protected readonly adding = signal(false);

  protected async addToCart(): Promise<void> {
    // Only customers have a cart: log in first, then come back to this product
    if (!this.auth.loggedIn()) {
      await this.auth.login(this.router.url);
      return;
    }
    this.adding.set(true);
    try {
      await this.cart.add(this.id());
      this.snackBar.open('Added to your cart', 'OK', { duration: 3000 });
    } catch {
      this.snackBar.open('The product could not be added. Please try again.', 'OK', { duration: 5000 });
    } finally {
      this.adding.set(false);
    }
  }
}
