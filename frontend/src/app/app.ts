import { Component, inject, signal } from '@angular/core';
import { MatBadge } from '@angular/material/badge';
import { MatAnchor, MatButton, MatIconAnchor } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatToolbar } from '@angular/material/toolbar';
import { Router, RouterLink, RouterOutlet } from '@angular/router';
import { AuthService } from './auth/auth-service';
import { CartStore } from './cart/cart-store';

// The shell around every page: the toolbar (the shop's name, the cart, and who is logged in), and below it
// <router-outlet />, where the router shows the page that matches the URL
@Component({
  imports: [MatAnchor, MatBadge, MatButton, MatIcon, MatIconAnchor, MatToolbar, RouterLink, RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  protected readonly title = signal('Shop');
  protected readonly auth = inject(AuthService);
  protected readonly cart = inject(CartStore);
  private readonly router = inject(Router);

  // After the login, Keycloak sends the browser back to the page it was on
  protected login(): void {
    this.auth.login(this.router.url);
  }
}
