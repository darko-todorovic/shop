import { Component, signal } from '@angular/core';
import { MatToolbar } from '@angular/material/toolbar';
import { RouterLink, RouterOutlet } from '@angular/router';

// The shell around every page: the toolbar, and below it <router-outlet />, where the router shows the page that
// matches the URL (the routes come in 12.2)
@Component({
  imports: [MatToolbar, RouterLink, RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  protected readonly title = signal('Shop');
}
