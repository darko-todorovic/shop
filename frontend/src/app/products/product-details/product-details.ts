import { CurrencyPipe } from '@angular/common';
import { Component, computed, inject, input, numberAttribute } from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { RouterLink } from '@angular/router';
import { hasStatus } from '../../shared/http-errors';
import { ProductService } from '../product-service';

// The product details page (/products/7)
@Component({
  imports: [CurrencyPipe, MatCardModule, RouterLink],
  selector: 'app-product-details',
  styleUrl: './product-details.scss',
  templateUrl: './product-details.html',
})
export class ProductDetails {
  // The :id from the route's path. required: the route always has one
  readonly id = input.required({ transform: numberAttribute });

  protected readonly product = inject(ProductService).findById(() => this.id());
  // computed: recalculated only when the resource's error changes
  protected readonly notFound = computed(() => hasStatus(this.product.error(), 404));
}
