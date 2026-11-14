import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { FieldTree, form, FormField, FormRoot, maxLength, min, required } from '@angular/forms/signals';
import { MatAnchor, MatButton } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { CategoryService } from '../../categories/category-service';
import { Product } from '../../products/product';
import { ProductRequest, ProductService } from '../../products/product-service';
import { hasStatus, invalidFields, problemDetail } from '../../shared/http-errors';
import { optionalNumber } from '../../shared/route-params';

// What the form edits. null: nothing typed or chosen yet
interface ProductModel {
  name: string;
  description: string;
  price: number | null;
  stock: number | null;
  categoryId: number | null;
}

const NEW_PRODUCT: ProductModel = { name: '', description: '', price: null, stock: 0, categoryId: null };

// Admin: create a product (/admin/products/new) or change one (/admin/products/7)
@Component({
  imports: [FormField, FormRoot, MatAnchor, MatButton, MatFormFieldModule, MatInput, MatSelectModule, RouterLink],
  selector: 'app-product-form',
  styleUrl: './product-form.scss',
  templateUrl: './product-form.html',
})
export class ProductForm {
  // The :id from the URL; none for "new"
  readonly id = input(undefined, { transform: optionalNumber });

  private readonly products = inject(ProductService);
  private readonly router = inject(Router);
  protected readonly categories = inject(CategoryService).findAll();
  // Editing: the product to change (no request for a new one)
  protected readonly product = this.products.findById(() => this.id());
  protected readonly editing = computed(() => this.id() !== undefined);
  protected readonly notFound = computed(() => hasStatus(this.product.error(), 404));
  protected readonly saveError = signal<string | undefined>(undefined);

  // The form's data: empty for a new product; for an edit, the product's values as soon as it has loaded
  private readonly model = linkedSignal<ProductModel>(() =>
    this.product.hasValue() ? toModel(this.product.value()) : NEW_PRODUCT,
  );
  // The rules match catalog's ProductRequest, so a mistake shows next to its field before anything is sent.
  // catalog checks them again: the form only helps the admin
  protected readonly form = form(
    this.model,
    (product) => {
      required(product.name, { message: 'Enter a name' });
      maxLength(product.name, 200, { message: 'At most 200 characters' });
      maxLength(product.description, 2000, { message: 'At most 2000 characters' });
      required(product.price, { message: 'Enter a price' });
      min(product.price, 0, { message: 'The price cannot be negative' });
      required(product.stock, { message: 'Enter the stock' });
      min(product.stock, 0, { message: 'The stock cannot be negative' });
      required(product.categoryId, { message: 'Choose a category' });
    },
    // Runs only when every rule passes; otherwise the form marks all fields as touched, so their errors show
    { submission: { action: async () => this.save() } },
  );

  // The first error of a field, once the admin has been in it (or tried to save)
  protected errorOf(field: FieldTree<unknown>): string | undefined {
    const state = field();
    return state.touched() ? state.errors()[0]?.message : undefined;
  }

  private async save(): Promise<void> {
    this.saveError.set(undefined);
    const value = this.model();
    const request: ProductRequest = {
      name: value.name.trim(),
      description: value.description.trim() || null,
      price: value.price!,
      stock: value.stock!,
      categoryId: value.categoryId!,
    };
    const id = this.id();
    try {
      if (id === undefined) {
        await this.products.create(request);
      } else {
        await this.products.update(id, request);
      }
      await this.router.navigate(['/admin/products']);
    } catch (error) {
      const fields = invalidFields(error);
      this.saveError.set(
        fields.length > 0
          ? `catalog refused: ${fields.join('; ')}`
          : (problemDetail(error) ?? 'The product could not be saved. Please try again.'),
      );
    }
  }
}

function toModel(product: Product): ProductModel {
  return {
    name: product.name,
    description: product.description ?? '',
    price: product.price,
    stock: product.stock,
    categoryId: product.category.id,
  };
}
