import { Routes } from '@angular/router';
import { ProductList } from './products/product-list/product-list';

// Which page the router shows in <router-outlet /> for which URL. The router tries the routes from top to bottom and
// takes the first that matches
export const routes: Routes = [
  // The home page is the product list. pathMatch 'full': only the empty URL, not every URL (they all start with '')
  { path: '', pathMatch: 'full', redirectTo: 'products' },
  // title: the browser tab's text while this page is shown
  { path: 'products', component: ProductList, title: 'Products · Shop' },
  // Any other URL: back to the product list
  { path: '**', redirectTo: 'products' },
];
