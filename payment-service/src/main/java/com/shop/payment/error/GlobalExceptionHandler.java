package com.shop.payment.error;

import com.shop.payment.event.PaymentEventNotPublishedException;
import com.shop.payment.stripe.StripeUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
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

// The same error format as the other services (ProblemDetail, RFC 9457), copied from catalog and order: a client
// should see one format from every service. The parent class already handles Spring's own errors (unreadable JSON,
// unknown URL, wrong HTTP method...). Only the parts payment needs are copied
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // One invalid field in a request: {"field": "items[0].quantity", "message": "must be greater than or equal to 1"}
    public record InvalidField(String field, String message) {
    }

    // Stripe cannot be reached, is too slow or has a problem of its own. Temporary: 503, "try again later".
    // order retries, and gets the same page thanks to Stripe's idempotency key
    @ExceptionHandler(StripeUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handleStripeUnavailable(StripeUnavailableException e) {
        log.warn("Stripe unavailable: {}", NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment is temporarily unavailable, please try again later");
    }

    // Kafka did not confirm a payment event: the webhook was rolled back. 503, and Stripe sends the webhook again
    @ExceptionHandler(PaymentEventNotPublishedException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handleEventNotPublished(PaymentEventNotPublishedException e) {
        log.warn("{}: {}", e.getMessage(), NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment is temporarily unavailable, please try again later");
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

    // Everything we did not expect (a bug, a rejected Stripe key, the database is down...). The client gets a neutral
    // message; the real cause goes to the log only, because exception messages can reveal internals
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("Unexpected error", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side");
    }
}
