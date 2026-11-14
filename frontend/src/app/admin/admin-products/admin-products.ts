import { CurrencyPipe } from '@angular/common';
import { Component, inject, input, numberAttribute } from '@angular/core';
import { MatAnchor, MatIconAnchor, MatIconButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTableModule } from '@angular/material/table';
import { Router, RouterLink } from '@angular/router';
import { Product } from '../../products/product';
import { ProductService } from '../../products/product-service';
import { problemDetail } from '../../shared/http-errors';

const FIRST_PAGE = 0;
const PAGE_SIZE = 20;

// Admin: all products in a table, with "edit" and "delete" (/admin/products, admins only)
@Component({
  imports: [
    CurrencyPipe,
    MatAnchor,
    MatIcon,
    MatIconAnchor,
    MatIconButton,
    MatPaginator,
    MatTableModule,
    RouterLink,
  ],
  selector: 'app-admin-products',
  styleUrl: './admin-products.scss',
  templateUrl: './admin-products.html',
})
export class AdminProducts {
  readonly page = input(FIRST_PAGE, {
    transform: (value: unknown) => numberAttribute(value, FIRST_PAGE),
  });
  readonly size = input(PAGE_SIZE, {
    transform: (value: unknown) => numberAttribute(value, PAGE_SIZE),
  });

  private readonly service = inject(ProductService);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  protected readonly products = this.service.search(() => ({ page: this.page(), size: this.size() }));
  protected readonly columns = ['name', 'category', 'price', 'stock', 'actions'];

  protected changePage(event: PageEvent): void {
    this.router.navigate(['/admin/products'], {
      queryParams: { page: event.pageIndex, size: event.pageSize },
    });
  }

  protected async delete(product: Product): Promise<void> {
    // The browser's own yes/no question: enough for an admin page
    if (!window.confirm(`Delete "${product.name}"? This cannot be undone.`)) {
      return;
    }
    try {
      await this.service.delete(product.id);
      this.snackBar.open(`"${product.name}" was deleted`, 'OK', { duration: 3000 });
      this.products.reload();
    } catch (error) {
      this.snackBar.open(problemDetail(error) ?? 'The product could not be deleted.', 'OK', { duration: 6000 });
    }
  }
}
