package com.shop.notification;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

// order-service's event "the order was paid", from the topic orders.paid. notification's own copy, with only the
// fields the email needs: the JSON has more (occurredAt, customerId, productId), and Jackson skips those.
// Everything comes from the event itself: notification has no database to look anything up in
record OrderPaid(
        UUID eventId,
        Long orderId,
        String customerEmail,  // empty for orders placed before step 9.4, or with a token without an email
        List<Item> items,
        BigDecimal total) {

    record Item(String productName, BigDecimal unitPrice, int quantity) {
    }
}
