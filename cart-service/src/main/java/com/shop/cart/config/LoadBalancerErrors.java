package com.shop.cart.config;

// How Spring Cloud LoadBalancer says "this service has no running instance at all" (it was stopped cleanly and
// signed out of Eureka): an IllegalStateException thrown BEFORE any HTTP request is made, so it is no
// ResourceAccessException. For the caller it means the same: the service is unavailable right now.
// A copy of order-service's (services share no code). ProductCatalog asks this class instead of catching every
// IllegalStateException: that would also hide real bugs, which must stay a 500
public final class LoadBalancerErrors {

    private LoadBalancerErrors() {
    }

    // The message is the only sign Spring Cloud gives (BlockingLoadBalancerClient). CatalogNoInstancesIntegrationTest
    // uses a real load-balanced client without instances, so a library upgrade that changes the message is noticed
    public static boolean isNoInstanceAvailable(IllegalStateException e) {
        return e.getMessage() != null && e.getMessage().startsWith("No instances available for ");
    }
}
