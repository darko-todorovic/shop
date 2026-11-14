import { Component, inject, signal } from '@angular/core';
import { form, FormField, FormRoot, maxLength, required } from '@angular/forms/signals';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatSnackBar } from '@angular/material/snack-bar';
import { RouterLink } from '@angular/router';
import { Category } from '../../categories/category';
import { CategoryService } from '../../categories/category-service';
import { problemDetail } from '../../shared/http-errors';

// Admin: the categories (/admin/categories, admins only): add, rename, delete
@Component({
  imports: [FormField, FormRoot, MatButton, MatFormFieldModule, MatIcon, MatIconButton, MatInput, RouterLink],
  selector: 'app-admin-categories',
  styleUrl: './admin-categories.scss',
  templateUrl: './admin-categories.html',
})
export class AdminCategories {
  private readonly service = inject(CategoryService);
  private readonly snackBar = inject(MatSnackBar);
  protected readonly categories = this.service.findAll();

  private readonly newCategory = signal({ name: '' });
  protected readonly form = form(
    this.newCategory,
    (category) => {
      required(category.name, { message: 'Enter a name' });
      maxLength(category.name, 100, { message: 'At most 100 characters' });
    },
    { submission: { action: async () => this.add() } },
  );

  protected nameError(): string | undefined {
    const name = this.form.name();
    return name.touched() ? name.errors()[0]?.message : undefined;
  }

  private async add(): Promise<void> {
    try {
      await this.service.create(this.newCategory().name.trim());
      // An empty box again, and not "touched": no "Enter a name" right after adding
      this.form().reset({ name: '' });
      this.categories.reload();
    } catch (error) {
      this.tell(problemDetail(error) ?? 'The category could not be added.');
    }
  }

  protected async rename(category: Category): Promise<void> {
    // The browser's own text question: enough for an admin page
    const name = window.prompt(`New name for "${category.name}":`, category.name)?.trim();
    if (!name || name === category.name) {
      return;
    }
    try {
      await this.service.rename(category.id, name);
      this.categories.reload();
    } catch (error) {
      this.tell(problemDetail(error) ?? 'The category could not be renamed.');
    }
  }

  protected async delete(category: Category): Promise<void> {
    if (!window.confirm(`Delete the category "${category.name}"?`)) {
      return;
    }
    try {
      await this.service.delete(category.id);
      this.categories.reload();
    } catch (error) {
      // 409 from catalog: the category still has products
      this.tell(problemDetail(error) ?? 'The category could not be deleted.');
    }
  }

  private tell(message: string): void {
    this.snackBar.open(message, 'OK', { duration: 6000 });
  }
}
