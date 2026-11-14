package com.shop.catalog.reservation;

import com.shop.catalog.IntegrationTest;
import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import com.shop.catalog.product.Product;
import com.shop.catalog.product.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// What happens to an order's reservations when the order ends: paid (confirm) or cancelled (release). The service
// against real Postgres and Redis, as the Kafka listener (step 9.2b) calls it. Every test starts with order 17
// holding the only Chess Set and 2 of the 10 Clean Code books
@IntegrationTest
class ReservationOutcomeIntegrationTest {

    @Autowired
    StockReservationService service;

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    StockReservationRepository reservationRepository;

    private Product chessSet;
    private Product cleanCode;

    @BeforeEach
    void setUp() {
        deleteEverything();
        Category games = categoryRepository.save(new Category("Games"));
        Category books = categoryRepository.save(new Category("Books"));
        chessSet = productRepository.save(new Product("Chess Set", null, new BigDecimal("59.00"), 1, games));
        cleanCode = productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));
        service.reserve(new ReservationRequest(17L, List.of(
                new ReservationRequest.Item(chessSet.getId(), 1),
                new ReservationRequest.Item(cleanCode.getId(), 2))));
    }

    // Also AFTER each test: other test classes delete all products, and a reservation left behind would stop them
    @AfterEach
    void deleteEverything() {
        reservationRepository.deleteAllInBatch();
        productRepository.deleteAllInBatch();
        categoryRepository.deleteAllInBatch();
    }

    @Test
    void aPaidOrderKeepsItsStock() {
        service.confirm(17);

        assertThat(statusesOf(17)).containsOnly(ReservationStatus.CONFIRMED);
        assertThat(stockOf(chessSet)).isZero();
        assertThat(stockOf(cleanCode)).isEqualTo(8);
    }

    // The first read puts Clean Code into the Redis cache with stock 8: after the release it must show 10 at once
    @Test
    void aCancelledOrderGivesItsStockBack() {
        assertThat(mvc.get().uri("/products/{id}", cleanCode.getId()))
                .bodyJson().extractingPath("$.stock").isEqualTo(8);

        service.release(17);

        assertThat(statusesOf(17)).containsOnly(ReservationStatus.RELEASED);
        assertThat(stockOf(chessSet)).isEqualTo(1);
        assertThat(stockOf(cleanCode)).isEqualTo(10);
        assertThat(mvc.get().uri("/products/{id}", cleanCode.getId()))
                .bodyJson().extractingPath("$.stock").isEqualTo(10);
    }

    // Kafka delivers at least once: a second OrderCancelled must not give the stock back twice, and a second OrderPaid
    // is not a conflict
    @Test
    void theSameOutcomeAgainChangesNothing() {
        service.reserve(new ReservationRequest(18L, List.of(new ReservationRequest.Item(cleanCode.getId(), 3))));

        service.release(17);
        service.release(17);
        service.confirm(18);
        service.confirm(18);

        assertThat(statusesOf(17)).containsOnly(ReservationStatus.RELEASED);
        assertThat(statusesOf(18)).containsOnly(ReservationStatus.CONFIRMED);
        assertThat(stockOf(chessSet)).isEqualTo(1);
        assertThat(stockOf(cleanCode)).isEqualTo(7); // 10 - 3 for order 18; order 17's 2 came back once
    }

    @Test
    void aReleasedReservationCannotBeConfirmed() {
        service.release(17);

        assertThatThrownBy(() -> service.confirm(17))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("cannot go from RELEASED to CONFIRMED");
        assertThat(statusesOf(17)).containsOnly(ReservationStatus.RELEASED);
    }

    // The stock was sold: it must not come back
    @Test
    void aConfirmedReservationCannotBeReleased() {
        service.confirm(17);

        assertThatThrownBy(() -> service.release(17))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("cannot go from CONFIRMED to RELEASED");
        assertThat(statusesOf(17)).containsOnly(ReservationStatus.CONFIRMED);
        assertThat(stockOf(cleanCode)).isEqualTo(8);
    }

    // A draft cancelled before anything was reserved for it (step 9.3): nothing to do, and no error
    @Test
    void anOrderWithoutReservationsHasNothingToRelease() {
        assertThatCode(() -> service.release(99)).doesNotThrowAnyException();
    }

    // A paid order always had its stock reserved: none means something is wrong
    @Test
    void aPaidOrderWithoutReservationsIsAnError() {
        assertThatThrownBy(() -> service.confirm(99))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Order 99 was paid, but has no stock reservations");
    }

    private List<ReservationStatus> statusesOf(long orderId) {
        return reservationRepository.findByOrderIdOrderById(orderId).stream().map(StockReservation::getStatus).toList();
    }

    private int stockOf(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }
}
