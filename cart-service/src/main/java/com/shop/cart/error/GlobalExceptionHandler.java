package com.shop.cart.error;

import com.shop.cart.catalog.CatalogUnavailableException;
import com.shop.cart.catalog.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Comparator;
import java.util.List;

// The same error format as catalog-service (ProblemDetail, RFC 9457, with an "errors" list for invalid fields),
// copied from there: a client such as the shop's web app should see one format from every service.
// Only the parts cart needs are copied, plus a 503 for Redis
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // One invalid field in a request: {"field": "quantity", "message": "must be less than or equal to 99"}
    public record InvalidField(String field, String message) {
    }

    // @Valid failed: the parent class handles this, we only add the list of invalid fields to its answer
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<InvalidField> invalidFields = e.getBindingResult().getFieldErrors().stream()
                .map(error -> new InvalidField(error.getField(), error.getDefaultMessage()))
                .sorted(Comparator.comparing(InvalidField::field))
                .toList();

        ProblemDetail problem = e.getBody();
        problem.setDetail("The request contains invalid fields");
        problem.setProperty("errors", invalidFields);
        return handleExceptionInternal(e, problem, headers, status, request);
    }

    // The product id is in the URL (PUT /cart/items/999999), so an unknown one is a 404, like in catalog-service
    @ExceptionHandler(ProductNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ProblemDetail handleProductNotFound(ProductNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    // Without catalog, cart can neither check a product nor show names and prices. Temporary: 503, like for Redis.
    // The client is not told why: that catalog exists is an internal detail
    @ExceptionHandler(CatalogUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handleCatalogUnavailable(CatalogUnavailableException e) {
        // e.getCause() is what the HTTP client threw; its message names the request ("I/O error on GET request
        // for http://..."). The innermost cause says what went wrong underneath (refused, timed out, ...)
        log.warn("catalog-service unavailable: {} (cause: {})",
                e.getCause().getMessage(), NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The cart is temporarily unavailable, please try again later");
    }

    // For catalog, Redis is only a cache it can do without. For cart, Redis IS the storage: without it there is
    // no cart at all. Connection refused or no answer within the timeout -> 503 Service Unavailable, which tells
    // the client "temporary, try again later", unlike 500, which means "we have a bug"
    @ExceptionHandler({RedisConnectionFailureException.class, QueryTimeoutException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handleRedisUnavailable(DataAccessException e) {
        log.warn("Redis unavailable: {}", NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The cart is temporarily unavailable, please try again later");
    }

    // Everything we did not expect (a bug...). The client gets a neutral message;
    // the real cause goes to the log only, because exception messages can reveal internals
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("Unexpected error", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side");
    }
}
