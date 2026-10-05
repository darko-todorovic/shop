package com.shop.catalog.error;

// Something the client asked for by its id does not exist. GlobalExceptionHandler turns it into 404
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
