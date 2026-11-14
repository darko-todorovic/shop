import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { INCLUDE_BEARER_TOKEN_INTERCEPTOR_CONFIG, includeBearerTokenInterceptor } from 'keycloak-angular';
import { routes } from './app.routes';
import { apiRequests, provideKeycloakLogin } from './auth/keycloak';

// The router, also used by the page tests. withComponentInputBinding: the router hands the URL's parameters (path,
// query) to the page's inputs of the same name, e.g. ?page=2 to ProductList's page input
export const routerProviders = provideRouter(routes, withComponentInputBinding());

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    routerProviders,
    provideKeycloakLogin(),
    // HttpClient with an interceptor: a function every request passes through. This one refreshes the token if it
    // is about to run out, and adds "Authorization: Bearer <token>" to the requests in apiRequests, when logged in
    provideHttpClient(withInterceptors([includeBearerTokenInterceptor])),
    { provide: INCLUDE_BEARER_TOKEN_INTERCEPTOR_CONFIG, useValue: [apiRequests] },
  ],
};
