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
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// POST /internal/stock-reservations through the whole service: security -> controller -> service -> real Postgres
// and Redis. Every test starts with a Chess Set (1 in stock) and Clean Code (10 in stock)
@IntegrationTest
class StockReservationIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    StockReservationRepository reservationRepository;

    @Autowired
    PlatformTransactionManager transactionManager;

    private Product chessSet;
    private Product cleanCode;

    @BeforeEach
    void setUp() {
        deleteEverything();
        Category games = categoryRepository.save(new Category("Games"));
        Category books = categoryRepository.save(new Category("Books"));
        chessSet = productRepository.save(new Product("Chess Set", null, new BigDecimal("59.00"), 1, games));
        cleanCode = productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));
    }

    // Also AFTER each test: the other test classes delete all products without knowing about reservations, and a
    // reservation left behind would stop them (its foreign key to the product)
    @AfterEach
    void deleteEverything() {
        reservationRepository.deleteAllInBatch(); // reservations first: they point to products
        productRepository.deleteAllInBatch();
        categoryRepository.deleteAllInBatch();
    }

    @Test
    void reservesStockForEveryItemOfTheOrder() {
        assertThat(reserve(17, item(chessSet, 1), item(cleanCode, 2)))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"orderId": 17,
                         "items": [
                           {"productId": %d, "quantity": 1, "status": "RESERVED"},
                           {"productId": %d, "quantity": 2, "status": "RESERVED"}
                         ]}
                        """.formatted(chessSet.getId(), cleanCode.getId()));

        assertThat(stockOf(chessSet)).isZero();
        assertThat(stockOf(cleanCode)).isEqualTo(8);
    }

    // Clean Code comes first and has enough: it IS subtracted and its row inserted, then the Chess Set is short.
    // The exception rolls the whole transaction back, so the database forgets the Clean Code part too
    @Test
    void notEnoughOfOneProductReservesNothing() {
        assertThat(reserve(17, item(cleanCode, 2), item(chessSet, 2)))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().isLenientlyEqualTo("""
                        {"status": 409, "detail": "Not enough stock for order 17",
                         "shortages": [{"productId": %d, "requested": 2, "available": 1}]}
                        """.formatted(chessSet.getId()));

        assertThat(stockOf(cleanCode)).isEqualTo(10);
        assertThat(stockOf(chessSet)).isEqualTo(1);
        assertThat(reservationRepository.count()).isZero();
    }

    // For example a product deleted from the catalog after it went into the cart
    @Test
    void aProductThatDoesNotExistHasNothingAvailable() {
        assertThat(reserve(17, item(999999L, 1)))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().isLenientlyEqualTo("""
                        {"shortages": [{"productId": 999999, "requested": 1, "available": 0}]}
                        """);
    }

    // order-service repeats a request when the answer got lost (a timeout). The stock must be taken only once
    @Test
    void theSameOrderTwiceIsReservedOnlyOnce() {
        assertThat(reserve(17, item(cleanCode, 2))).hasStatusOk();

        assertThat(reserve(17, item(cleanCode, 2)))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"orderId": 17, "items": [{"productId": %d, "quantity": 2, "status": "RESERVED"}]}
                        """.formatted(cleanCode.getId()));

        assertThat(stockOf(cleanCode)).isEqualTo(8); // not 6
        assertThat(reservationRepository.count()).isEqualTo(1);
    }

    @Test
    void invalidRequestsAreRejected() {
        assertThat(post("{\"orderId\": 17, \"items\": []}"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("items");

        assertThat(reserve(17, item(cleanCode, 0)))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("items[0].quantity");

        assertThat(reserve(17, item(cleanCode, 1), item(cleanCode, 1)))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Product " + cleanCode.getId() + " appears more than once");

        assertThat(stockOf(cleanCode)).isEqualTo(10);
    }

    // Only other services: not a customer, not even an admin
    @Test
    void onlyServicesMayReserveStock() {
        String request = "{\"orderId\": 17, \"items\": [%s]}".formatted(item(cleanCode, 1));

        assertThat(mvc.post().uri("/internal/stock-reservations")
                .contentType(MediaType.APPLICATION_JSON).content(request))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/internal/stock-reservations").with(withRole("customer"))
                .contentType(MediaType.APPLICATION_JSON).content(request))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/internal/stock-reservations").with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON).content(request))
                .hasStatus(HttpStatus.FORBIDDEN);

        assertThat(stockOf(cleanCode)).isEqualTo(10);
    }

    // The first read puts Clean Code into the Redis cache with stock 10. Without evicting it after the reservation,
    // the second read would still say 10 (until the entry expires)
    @Test
    void theNewStockIsShownAtOnce() {
        assertThat(mvc.get().uri("/products/{id}", cleanCode.getId()))
                .bodyJson().extractingPath("$.stock").isEqualTo(10);

        assertThat(reserve(17, item(cleanCode, 2))).hasStatusOk();

        assertThat(mvc.get().uri("/products/{id}", cleanCode.getId()))
                .bodyJson().extractingPath("$.stock").isEqualTo(8);
    }

    // The race from the live demo, step by step in one thread, so it happens the same way every time.
    // Transaction 1 reads Clean Code (stock 10, version 0). Before it writes, transaction 2 reads the same row, takes 1
    // piece and commits (stock 9, version 1). Then transaction 1 takes 2 pieces from its OLD copy: 10 - 2 = 8.
    // Without @Version its UPDATE would overwrite the 9: 3 pieces taken, but the stock would say only 2 are gone
    // (a lost update). With @Version, its "where id = ? and version = 0" finds no row, and its commit fails
    @Test
    void aChangeBasedOnAnOldVersionIsRejected() {
        TransactionTemplate first = new TransactionTemplate(transactionManager);
        TransactionTemplate second = new TransactionTemplate(transactionManager);
        // REQUIRES_NEW: a transaction of its own (with its own database connection), committed when it ends,
        // while the first one waits, still open
        second.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> first.executeWithoutResult(status -> {
            Product oldCopy = productRepository.findById(cleanCode.getId()).orElseThrow();

            second.executeWithoutResult(s -> productRepository.findById(cleanCode.getId()).orElseThrow()
                    .removeStock(1));

            oldCopy.removeStock(2);
        })).isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(stockOf(cleanCode)).isEqualTo(9); // the second transaction's change is kept
    }

    @Test
    void aProductWithReservationsCannotBeDeleted() {
        assertThat(reserve(17, item(cleanCode, 2))).hasStatusOk();

        assertThat(mvc.delete().uri("/products/{id}", cleanCode.getId()).with(withRole("admin")))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Product " + cleanCode.getId() + " has stock reservations");
    }

    // As order-service will call it: with a token that has the "service" role
    private MvcTestResult reserve(long orderId, String... items) {
        return post("{\"orderId\": %d, \"items\": [%s]}".formatted(orderId, String.join(", ", items)));
    }

    private MvcTestResult post(String body) {
        return mvc.post().uri("/internal/stock-reservations").with(withRole("service"))
                .contentType(MediaType.APPLICATION_JSON).content(body)
                .exchange();
    }

    private static String item(Product product, int quantity) {
        return item(product.getId(), quantity);
    }

    private static String item(long productId, int quantity) {
        return "{\"productId\": %d, \"quantity\": %d}".formatted(productId, quantity);
    }

    // Read again from the database, not the object from setUp (that one still has the old stock)
    private int stockOf(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }
}
