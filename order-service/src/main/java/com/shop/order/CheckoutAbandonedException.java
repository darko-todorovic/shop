package com.shop.order;

// A checkout came with the key of an attempt that was cancelled before it was placed (its first request ended with
// a 503, and the clean-up cancelled the draft, step 9.3). That attempt is over; a new checkout needs a new
// Idempotency-Key. -> 409
public class CheckoutAbandonedException extends RuntimeException {

    public CheckoutAbandonedException() {
        super("This checkout did not go through and was cancelled, please check out again");
    }
}
