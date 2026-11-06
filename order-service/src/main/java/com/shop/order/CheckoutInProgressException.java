package com.shop.order;

// A checkout came with the key of an attempt that is still a draft: the first request has not finished. -> 409
public class CheckoutInProgressException extends RuntimeException {

    public CheckoutInProgressException() {
        super("This checkout is still in progress, please wait a moment");
    }
}
