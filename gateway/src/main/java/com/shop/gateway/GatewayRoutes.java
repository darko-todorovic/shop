package com.shop.gateway;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.setPath;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.stripPrefix;
import static org.springframework.cloud.gateway.server.mvc.filter.LoadBalancerFilterFunctions.lb;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.web.servlet.function.RequestPredicates.path;

// Where every request from outside goes. One route per service, each made of three parts:
//   - a PREDICATE: when the route applies (here: the path starts with /api/products, ...)
//   - FILTERS: what changes on the way (stripPrefix(1) takes "/api" off: /api/products/1 -> /products/1, exactly the
//     path the service already has)
//   - a TARGET: lb("catalog-service") looks the name up in Eureka and picks one running instance for every request
//     (load balancing); http() then forwards the request there, with its method, headers (the token too) and body,
//     and returns the service's answer unchanged
//
// The client sees resources (/api/products, /api/cart, /api/orders), not services: which service owns what stays
// the gateway's business. A path no route matches is a 404 from the gateway itself. That includes /internal/**:
// stock reservations and payment pages are for the services among themselves, and simply do not exist from outside.
// Service-to-service calls (order -> catalog, order -> payment) never pass through here: they find each other in Eureka
@Configuration(proxyBeanMethods = false)
class GatewayRoutes {

    // Products and categories: catalog-service
    @Bean
    RouterFunction<ServerResponse> catalogRoute() {
        return route("catalog")
                .route(path("/api/products/**").or(path("/api/categories/**")), http())
                .before(stripPrefix(1))
                .filter(lb("catalog-service"))
                .build();
    }

    // The customer's cart: cart-service
    @Bean
    RouterFunction<ServerResponse> cartRoute() {
        return route("cart")
                .route(path("/api/cart/**"), http())
                .before(stripPrefix(1))
                .filter(lb("cart-service"))
                .build();
    }

    // "My orders" and checkout: order-service
    @Bean
    RouterFunction<ServerResponse> orderRoute() {
        return route("order")
                .route(path("/api/orders/**"), http())
                .before(stripPrefix(1))
                .filter(lb("order-service"))
                .build();
    }

    // The services' API descriptions, for the gateway's Swagger UI (step 11.3): /api/docs/catalog is catalog-service's
    // /v3/api-docs, and so on. setPath replaces the whole path (stripPrefix would leave "/docs/catalog")
    @Bean
    RouterFunction<ServerResponse> apiDocsRoutes() {
        return apiDocs("catalog", "catalog-service")
                .and(apiDocs("cart", "cart-service"))
                .and(apiDocs("order", "order-service"));
    }

    private static RouterFunction<ServerResponse> apiDocs(String name, String service) {
        return route(name + "-api-docs")
                .GET("/api/docs/" + name, http())
                .before(setPath("/v3/api-docs"))
                .filter(lb(service))
                .build();
    }
}
