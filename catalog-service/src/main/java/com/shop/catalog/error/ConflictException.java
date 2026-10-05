package com.shop.catalog.error;

// The request is valid, but it clashes with the current data (a duplicate name, a category still in use). -> 409
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
