import { Routes } from '@angular/router';
import { loggedInGuard } from './auth/guards';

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
  // :id is a route parameter: /products/7 opens this page with id "7"
  {
    path: 'products/:id',
    loadComponent: () =>
      import('./products/product-details/product-details').then((m) => m.ProductDetails),
    title: 'Product · Shop',
  },
  // canActivate: the guard runs first; without a login it sends the browser to Keycloak instead
  {
    path: 'cart',
    canActivate: [loggedInGuard],
    loadComponent: () => import('./cart/cart-page/cart-page').then((m) => m.CartPage),
    title: 'Cart · Shop',
  },
  {
    path: 'orders',
    canActivate: [loggedInGuard],
    loadComponent: () => import('./orders/order-list/order-list').then((m) => m.OrderList),
    title: 'My orders · Shop',
  },
  // One order; also where Stripe sends the customer back after the payment page
  {
    path: 'orders/:id',
    canActivate: [loggedInGuard],
    loadComponent: () => import('./orders/order-details/order-details').then((m) => m.OrderDetails),
    title: 'Order · Shop',
  },
  // Any other URL: back to the product list
  { path: '**', redirectTo: 'products' },
];
