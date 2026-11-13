package com.shop.catalog.reservation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

// Every pair of statuses: the diagram in ReservationStatus, one row per possible change (like order's OrderStatusTest)
class ReservationStatusTest {

    @ParameterizedTest(name = "{0} -> {1}: {2}")
    @CsvSource(delimiter = '|', textBlock = """
            # from    | to        | allowed
            RESERVED  | RESERVED  | false
            RESERVED  | CONFIRMED | true
            RESERVED  | RELEASED  | true
            CONFIRMED | RESERVED  | false
            CONFIRMED | CONFIRMED | false
            CONFIRMED | RELEASED  | false
            RELEASED  | RESERVED  | false
            RELEASED  | CONFIRMED | false
            RELEASED  | RELEASED  | false
            """)
    void onlyTheArrowsOfTheDiagramAreAllowed(ReservationStatus from, ReservationStatus to, boolean allowed) {
        assertThat(from.canMoveTo(to)).isEqualTo(allowed);
    }
}
