package com.shop.catalog.reservation;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// An INTERNAL endpoint: called by other services (order-service at checkout), never by a browser. /internal/** needs
// the "service" role, which no user has (SecurityConfig), and the gateway will never route it (Phase 11).
// @Hidden: not listed in Swagger UI, which documents the public API
@Hidden
@RestController
@RequestMapping("/internal/stock-reservations")
public class StockReservationController {

    private final StockReservationService reservationService;

    public StockReservationController(StockReservationService reservationService) {
        this.reservationService = reservationService;
    }

    // 200 with what is reserved, also when the same order is sent again (nothing is reserved twice).
    //
    // Two orders that want the last pieces at the same moment: the one that commits second fails (@Version in
    // Product). Retry it: the new attempt is a NEW transaction that reads the stock again, now 0, and answers 409
    // "not enough stock" like for any other customer who comes too late.
    // The retry is HERE, outside the service: the conflict only shows when the service's transaction commits, after
    // reserve() has returned. A retry inside that transaction would come too late, and would reuse the old data.
    // Up to 3 more attempts, 20 ms apart, plus up to 10 ms at random (jitter), so two requests that collided do not
    // collide again at exactly the same moment
    @Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 3, delay = 20, jitter = 10)
    @PostMapping
    public ReservationResponse reserve(@Valid @RequestBody ReservationRequest request) {
        return reservationService.reserve(request);
    }

    // Not enough stock: 409 in the same format as every other error (ProblemDetail), plus every missing product:
    // "shortages": [{"productId": 25, "requested": 2, "available": 1}].
    // An @ExceptionHandler in a controller handles only that controller's exceptions, and wins over the global
    // GlobalExceptionHandler. Only this controller can run into OutOfStockException, so it is handled here, and the
    // error package does not have to know about reservations
    @ExceptionHandler(OutOfStockException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ProblemDetail handleOutOfStock(OutOfStockException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setProperty("shortages", e.getShortages());
        return problem;
    }
}
