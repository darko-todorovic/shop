package com.shop.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.List;

// What order-service sends to get a payment page: its order's id, and the lines the customer sees and pays on
// Stripe's page. Names and prices as order copied them at checkout
public record CheckoutSessionRequest(
        @NotNull Long orderId,
        @NotEmpty List<@Valid Item> items) {

    public record Item(
            @NotBlank String name,
            // Euros with at most 2 decimals: Stripe counts in whole cents
            @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
            @NotNull @Min(1) Integer quantity) {
    }
}
