package com.shop.order;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

// Every pair of statuses, written out as a table: the diagram in OrderStatus, one row per possible change.
// A parameterized test runs the method once per row, with the row's values as its arguments (JUnit turns the text
// "PAID" into OrderStatus.PAID, and "true" into a boolean). Each row is reported as a test of its own
class OrderStatusTest {

    @ParameterizedTest(name = "{0} -> {1}: {2}")
    @CsvSource(delimiter = '|', textBlock = """
            # from          | to              | allowed
            NEW             | NEW             | false
            NEW             | PENDING_PAYMENT | true
            NEW             | PAID            | false
            NEW             | CANCELLED       | true
            PENDING_PAYMENT | NEW             | false
            PENDING_PAYMENT | PENDING_PAYMENT | false
            PENDING_PAYMENT | PAID            | true
            PENDING_PAYMENT | CANCELLED       | true
            PAID            | NEW             | false
            PAID            | PENDING_PAYMENT | false
            PAID            | PAID            | false
            PAID            | CANCELLED       | false
            CANCELLED       | NEW             | false
            CANCELLED       | PENDING_PAYMENT | false
            CANCELLED       | PAID            | false
            CANCELLED       | CANCELLED       | false
            """)
    void onlyTheArrowsOfTheDiagramAreAllowed(OrderStatus from, OrderStatus to, boolean allowed) {
        assertThat(from.canMoveTo(to)).isEqualTo(allowed);
    }
}
