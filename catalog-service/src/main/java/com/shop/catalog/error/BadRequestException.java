package com.shop.catalog.error;

// The client sent something wrong that Bean Validation cannot see (an unknown category id, a sort field). -> 400
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
