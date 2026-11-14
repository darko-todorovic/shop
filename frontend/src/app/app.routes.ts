import { Routes } from '@angular/router';

// Which page the router shows in <router-outlet /> for which URL. The router tries the routes from top to bottom and
// takes the first that matches
export const routes: Routes = [
  // The home page is the product list. pathMatch 'full': only the empty URL, not every URL (they all start with '')
  { path: '', pathMatch: 'full', redirectTo: 'products' },
  // loadComponent: the page and what only it uses (Material's paginator, ...) are built into a file of their own,
  // which the browser downloads the first time the page opens. The first download stays small as pages are added.
  // title: the browser tab's text while this page is shown
  {
    path: 'products',
    loadComponent: () => import('./products/product-list/product-list').then((m) => m.ProductList),
    title: 'Products · Shop',
  },
  // Any other URL: back to the product list
  { path: '**', redirectTo: 'products' },
];
