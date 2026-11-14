import { CurrencyPipe } from '@angular/common';
import { Component, inject, input, numberAttribute } from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { Router } from '@angular/router';
import { ProductService } from '../product-service';

const FIRST_PAGE = 0;
const PAGE_SIZE = 12;

// The product list page (/products): one page of products as cards, and a paginator. The page lives in the URL
// (/products?page=1&size=12), so reloading, the back button and a shared link all show the same page
@Component({
  imports: [CurrencyPipe, MatCardModule, MatPaginator],
  selector: 'app-product-list',
  styleUrl: './product-list.scss',
  templateUrl: './product-list.html',
})
export class ProductList {
  // The URL's query parameters, set by the router (withComponentInputBinding() in app.config.ts). They arrive as
  // text; numberAttribute turns them into numbers. A missing one arrives as undefined, so the default that counts is
  // the one numberAttribute falls back to, also for a broken one ("?page=abc")
  readonly page = input(FIRST_PAGE, {
    transform: (value: unknown) => numberAttribute(value, FIRST_PAGE),
  });
  readonly size = input(PAGE_SIZE, {
    transform: (value: unknown) => numberAttribute(value, PAGE_SIZE),
  });

  private readonly router = inject(Router);

  // Reads the page and size signals, so it loads again by itself whenever the URL changes them
  protected readonly products = inject(ProductService).search(() => ({
    page: this.page(),
    size: this.size(),
  }));

  // The paginator was clicked: only the URL changes here. The router then sets the inputs, and the resource loads
  protected changePage(event: PageEvent): void {
    this.router.navigate(['/products'], {
      queryParams: { page: event.pageIndex, size: event.pageSize },
    });
  }
}
