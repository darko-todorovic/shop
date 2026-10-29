package com.shop.order;

// The order does not exist, or it belongs to another customer: the caller must not be able to tell which
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(Long id) {
        super("Order " + id + " not found");
    }
}
