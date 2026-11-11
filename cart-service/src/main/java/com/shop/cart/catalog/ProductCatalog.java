package com.shop.cart.catalog;

import com.shop.cart.config.LoadBalancerErrors;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

// The only place in cart that knows catalog is reached over HTTP. It turns the HTTP client's exceptions into cart's
// own, so the rest of cart (CartService, the error handler) never sees another service's status codes.
// If catalog were ever reached differently (another URL, Kafka, a local copy), only this class would change
@Component
public class ProductCatalog {

    private final CatalogClient client;

    public ProductCatalog(CatalogClient client) {
        this.client = client;
    }

    public CatalogProduct getProduct(Long productId) {
        try {
            return client.getProduct(productId);
        } catch (HttpClientErrorException.NotFound e) {
            // catalog answered 404
            throw new ProductNotFoundException(productId);
        } catch (ResourceAccessException | HttpServerErrorException e) {
            // ResourceAccessException: no answer at all (not running, connection refused, timeout).
            // HttpServerErrorException: catalog answered 5xx, it failed itself
            throw new CatalogUnavailableException(e);
        } catch (IllegalStateException e) {
            // No catalog instance running at all (stopped and signed out of Eureka): unavailable too.
            // Any other IllegalStateException is a bug and stays a 500
            if (LoadBalancerErrors.isNoInstanceAvailable(e)) {
                throw new CatalogUnavailableException(e);
            }
            throw e;
        }
        // Any other error, for example 400 (our request to catalog was wrong), is a bug in cart:
        // it is not caught here and ends as a 500
    }
}
