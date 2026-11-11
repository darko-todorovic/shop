package com.shop.payment;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Only for order-service (role "service", SecurityConfig): no customer ever calls payment directly
@RestController
@RequestMapping("/internal/checkout-sessions")
public class CheckoutSessionController {

    private final CheckoutSessionService checkoutSessions;

    public CheckoutSessionController(CheckoutSessionService checkoutSessions) {
        this.checkoutSessions = checkoutSessions;
    }

    // The order's payment page: created now, or the one it already has. 200 either way: order only needs the page,
    // and whether it was created by this request or an earlier one makes no difference to it
    @PostMapping
    public CheckoutSessionResponse open(@Valid @RequestBody CheckoutSessionRequest request) {
        return checkoutSessions.open(request);
    }
}
