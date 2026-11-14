import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // withComponentInputBinding: the router hands the URL's parameters (path, query) to the page's inputs of the
    // same name, e.g. ?page=2 to ProductList's page input
    provideRouter(routes, withComponentInputBinding()),
  ],
};
