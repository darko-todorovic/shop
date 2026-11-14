import { CurrencyPipe } from '@angular/common';
import { Component, inject, input, linkedSignal, numberAttribute } from '@angular/core';
import { form, FormField, FormRoot } from '@angular/forms/signals';
import { MatIconButton } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { Params, Router, RouterLink } from '@angular/router';
import { CategoryService } from '../../categories/category-service';
import { optionalNumber } from '../../shared/route-params';
import { ProductService } from '../product-service';

const FIRST_PAGE = 0;
const PAGE_SIZE = 12;

// The product list page (/products): a search box, a category filter, one page of products as cards, and a
// paginator. Everything the customer chose lives in the URL (/products?categoryId=2&q=usb&page=1), so reloading,
// the back button and a shared link all show the same list
@Component({
  imports: [
    CurrencyPipe,
    FormField,
    FormRoot,
    MatCardModule,
    MatFormFieldModule,
    MatIcon,
    MatIconButton,
    MatInput,
    MatPaginator,
    MatSelectModule,
    RouterLink,
  ],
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
  readonly categoryId = input(undefined, { transform: optionalNumber });
  readonly q = input('', { transform: (value: string | undefined) => value?.trim() ?? '' });

  private readonly router = inject(Router);

  // Reads the URL's signals, so it loads again by itself whenever the URL changes one of them
  protected readonly products = inject(ProductService).search(() => ({
    page: this.page(),
    size: this.size(),
    categoryId: this.categoryId(),
    q: this.q(),
  }));
  protected readonly categories = inject(CategoryService).findAll();

  // The search box, as a signal form: the form reads and writes this model signal. linkedSignal: the customer can
  // type into it, but when the URL's q changes (the back button, "clear"), it starts again from the URL's value
  private readonly searchModel = linkedSignal(() => ({ q: this.q() }));
  protected readonly searchForm = form(this.searchModel, {
    // What pressing Enter in the box does: a new search starts on the first page
    submission: {
      action: async (search) => {
        this.show({ q: search.q().value().trim() || null, page: null });
      },
    },
  });

  protected chooseCategory(categoryId: number | null): void {
    this.show({ categoryId, page: null });
  }

  protected changePage(event: PageEvent): void {
    this.show({ page: event.pageIndex, size: event.pageSize });
  }

  // Changes only the URL; the router then sets the inputs, and the resource loads. 'merge' keeps the other query
  // parameters, and null removes one (back to its default)
  protected show(changes: Params): void {
    this.router.navigate(['/products'], { queryParams: changes, queryParamsHandling: 'merge' });
  }
}
