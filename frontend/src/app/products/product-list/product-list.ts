import { CurrencyPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { ProductService } from '../product-service';

// The product list page (/products): the first page of products as cards
@Component({
  imports: [CurrencyPipe, MatCardModule],
  selector: 'app-product-list',
  styleUrl: './product-list.scss',
  templateUrl: './product-list.html',
})
export class ProductList {
  // inject(): asks Angular for the one ProductService. search() runs while the page is being created, so the request
  // is sent as soon as the page appears
  protected readonly products = inject(ProductService).search();
}
