import { Routes } from '@angular/router';
import { adminGuard, customerGuard } from './auth/guards';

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
  // canActivate: the guard runs first; without a login it sends the browser to Keycloak instead, and someone who
  // is not a customer to the product list
  {
    path: 'cart',
    canActivate: [customerGuard],
    loadComponent: () => import('./cart/cart-page/cart-page').then((m) => m.CartPage),
    title: 'Cart · Shop',
  },
  {
    path: 'orders',
    canActivate: [customerGuard],
    loadComponent: () => import('./orders/order-list/order-list').then((m) => m.OrderList),
    title: 'My orders · Shop',
  },
  // One order; also where Stripe sends the customer back after the payment page
  {
    path: 'orders/:id',
    canActivate: [customerGuard],
    loadComponent: () => import('./orders/order-details/order-details').then((m) => m.OrderDetails),
    title: 'Order · Shop',
  },
  // The admin pages. The guard on the parent route runs for every page below it
  {
    path: 'admin',
    canActivate: [adminGuard],
    children: [
      {
        path: 'products',
        loadComponent: () => import('./admin/admin-products/admin-products').then((m) => m.AdminProducts),
        title: 'Products · Admin · Shop',
      },
      // "new" is listed before ":id", so it is not read as an id
      {
        path: 'products/new',
        loadComponent: () => import('./admin/product-form/product-form').then((m) => m.ProductForm),
        title: 'New product · Admin · Shop',
      },
      {
        path: 'products/:id',
        loadComponent: () => import('./admin/product-form/product-form').then((m) => m.ProductForm),
        title: 'Change product · Admin · Shop',
      },
      {
        path: 'categories',
        loadComponent: () =>
          import('./admin/admin-categories/admin-categories').then((m) => m.AdminCategories),
        title: 'Categories · Admin · Shop',
      },
    ],
  },
  // Any other URL: back to the product list
  { path: '**', redirectTo: 'products' },
];
