import { Injectable } from '@angular/core';

// Leaving the app for another site (Stripe's payment page). A service of its own so tests can replace it: a test
// browser cannot really leave the page
@Injectable({ providedIn: 'root' })
export class BrowserLocation {
  assign(url: string): void {
    window.location.assign(url);
  }
}
