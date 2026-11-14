import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, inject, input, numberAttribute } from '@angular/core';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatTableModule } from '@angular/material/table';
import { Router, RouterLink } from '@angular/router';
import { statusLabel } from '../order';
import { OrderService } from '../order-service';

const FIRST_PAGE = 0;
const PAGE_SIZE = 10;

// "My orders" (/orders): the customer's orders, newest first, a page at a time. Like the product list, the page
// lives in the URL
@Component({
  imports: [CurrencyPipe, DatePipe, MatPaginator, MatTableModule, RouterLink],
  selector: 'app-order-list',
  styleUrl: './order-list.scss',
  templateUrl: './order-list.html',
})
export class OrderList {
  readonly page = input(FIRST_PAGE, {
    transform: (value: unknown) => numberAttribute(value, FIRST_PAGE),
  });
  readonly size = input(PAGE_SIZE, {
    transform: (value: unknown) => numberAttribute(value, PAGE_SIZE),
  });

  private readonly router = inject(Router);
  protected readonly orders = inject(OrderService).findMine(() => ({
    page: this.page(),
    size: this.size(),
  }));
  // The table's columns, in this order
  protected readonly columns = ['id', 'createdAt', 'status', 'total'];
  protected readonly statusLabel = statusLabel;

  protected changePage(event: PageEvent): void {
    this.router.navigate(['/orders'], { queryParams: { page: event.pageIndex, size: event.pageSize } });
  }
}
