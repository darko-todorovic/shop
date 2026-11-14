import { HttpClient } from '@angular/common/http';
import { computed, effect, inject, Injectable, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthService } from '../auth/auth-service';
import { Cart } from './cart';

// The logged-in customer's cart, shared by every component that shows or changes it: the toolbar's badge, the
// product page's "Add to cart" and the cart page. A store: one place holds the state in a signal, the components
// only read it and ask the store to change it. Each change goes to cart-service first, and its answer (the whole
// cart) becomes the new state, so the screen always shows what the server has
@Injectable({ providedIn: 'root' })
export class CartStore {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly url = `${environment.apiUrl}/cart`;

  private readonly state = signal<Cart | undefined>(undefined);
  // asReadonly: components can read the cart, but only the store can set it
  readonly cart = this.state.asReadonly();
  // How many pieces are in the cart, for the toolbar's badge
  readonly count = computed(
    () => this.state()?.items.reduce((sum, item) => sum + item.quantity, 0) ?? 0,
  );
  readonly loadFailed = signal(false);

  constructor() {
    // An effect runs now, and again whenever a signal it read changes: here, at every login and logout. Only
    // customers have a cart (cart-service answers 403 to anyone else)
    effect(() => {
      if (this.auth.isCustomer()) {
        this.load();
      } else {
        this.state.set(undefined);
      }
    });
  }

  // Loads the cart again (catalog's current names and prices)
  async load(): Promise<void> {
    try {
      this.state.set(await firstValueFrom(this.http.get<Cart>(this.url)));
      this.loadFailed.set(false);
    } catch {
      this.loadFailed.set(true);
    }
  }

  // One more piece of the product. cart-service's PUT sets the quantity (it does not add), so the store works
  // out the new one
  add(productId: number): Promise<void> {
    const inCart = this.state()?.items.find((item) => item.productId === productId)?.quantity ?? 0;
    return this.setQuantity(productId, inCart + 1);
  }

  // 0 removes the product. A failure is passed on to the caller, which tells the customer
  async setQuantity(productId: number, quantity: number): Promise<void> {
    const cart = await firstValueFrom(this.http.put<Cart>(`${this.url}/items/${productId}`, { quantity }));
    this.state.set(cart);
  }
}
