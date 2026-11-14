import { Component, inject, signal } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MatToolbar } from '@angular/material/toolbar';
import { Router, RouterLink, RouterOutlet } from '@angular/router';
import { AuthService } from './auth/auth-service';

// The shell around every page: the toolbar (the shop's name, and who is logged in), and below it <router-outlet />,
// where the router shows the page that matches the URL
@Component({
  imports: [MatButton, MatToolbar, RouterLink, RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  protected readonly title = signal('Shop');
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  // After the login, Keycloak sends the browser back to the page it was on
  protected login(): void {
    this.auth.login(this.router.url);
  }
}
