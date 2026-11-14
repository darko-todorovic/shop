import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';

// The router, also used by the page tests. withComponentInputBinding: the router hands the URL's parameters (path,
// query) to the page's inputs of the same name, e.g. ?page=2 to ProductList's page input
export const routerProviders = provideRouter(routes, withComponentInputBinding());

export const appConfig: ApplicationConfig = {
  providers: [provideBrowserGlobalErrorListeners(), routerProviders],
};
