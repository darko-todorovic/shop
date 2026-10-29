package com.shop.order;

// Checkout with an empty cart: there is nothing to order. -> 409
public class EmptyCartException extends RuntimeException {

    public EmptyCartException() {
        super("Your cart is empty");
    }
}
