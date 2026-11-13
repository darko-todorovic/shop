package com.shop.order;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.util.UUID;

import static com.shop.order.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.list;

// "My orders" through the whole service: HTTP request -> security -> controller -> service -> a real Postgres
@IntegrationTest
class OrderApiIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    OrderRepository orders;

    private Order aliceOlder;
    private Order carolOrder;
    private Order aliceNewer;

    // Runs before EVERY test: each test starts from the same three orders, whatever the previous test did
    @BeforeEach
    void setUp() {
        orders.deleteAll(); // cascade: the items of each order are deleted too
        aliceOlder = orders.save(order("alice-id", 5, "Clean Code", "39.90", 2));
        carolOrder = orders.save(order("carol-id", 6, "Chess Set", "59.00", 1));
        aliceNewer = orders.save(order("alice-id", 6, "Chess Set", "59.00", 1));
    }

    @Test
    void myOrdersAreListedNewestFirstWithoutOtherCustomersOrders() {
        var response = assertThat(mvc.get().uri("/orders").with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson();

        // Lenient: the response may contain more (createdAt), and the array order is NOT checked here...
        response.isLenientlyEqualTo("""
                {"content": [
                   {"id": %d, "status": "PENDING_PAYMENT", "total": 59.00},
                   {"id": %d, "status": "PENDING_PAYMENT", "total": 79.80}
                 ],
                 "page": {"size": 20, "number": 0, "totalElements": 2, "totalPages": 1}}
                """.formatted(aliceNewer.getId(), aliceOlder.getId()));
        // ...so the order is checked separately. No items in the list: they are only in the details
        response.extractingPath("$.content[*].id").convertTo(list(Long.class))
                .containsExactly(aliceNewer.getId(), aliceOlder.getId());
        response.extractingPath("$.content[0]").asMap().doesNotContainKey("items");
    }

    @Test
    void ordersComeInPages() {
        // Page 1 (the second page) with 1 order per page: alice's second newest order
        assertThat(mvc.get().uri("/orders?page=1&size=1").with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"content": [{"id": %d}],
                         "page": {"size": 1, "number": 1, "totalElements": 2, "totalPages": 2}}
                        """.formatted(aliceOlder.getId()));
    }

    // Sorted by id ascending, the older order would come first. The client cannot change the order of the list
    @Test
    void aSortParameterIsIgnored() {
        assertThat(mvc.get().uri("/orders?sort=id,asc").with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().extractingPath("$.content[*].id").convertTo(list(Long.class))
                .containsExactly(aliceNewer.getId(), aliceOlder.getId());
    }

    // Waiting for its payment, so it also says where to pay ("pay now")
    @Test
    void oneOrderComesWithItsItems() {
        assertThat(mvc.get().uri("/orders/{id}", aliceOlder.getId()).with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"id": %d, "status": "PENDING_PAYMENT", "total": 79.80,
                         "items": [
                           {"productId": 5, "name": "Clean Code", "unitPrice": 39.90, "quantity": 2, "lineTotal": 79.80}
                         ],
                         "checkoutUrl": "%s"}
                        """.formatted(aliceOlder.getId(), aliceOlder.getCheckoutUrl()));
    }

    // carol's order exists, but for alice it is "not found", word for word the same answer as for an id that does
    // not exist. A 403 would tell alice that order exists, and with ids counting up she could learn how many
    // orders the shop has, or how fast they come in
    @Test
    void anotherCustomersOrderIsNotFoundLikeAnOrderThatDoesNotExist() {
        assertThat(mvc.get().uri("/orders/{id}", carolOrder.getId()).with(user("carol-id", "customer")))
                .hasStatusOk();

        assertThat(mvc.get().uri("/orders/{id}", carolOrder.getId()).with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("Order " + carolOrder.getId() + " not found");
        assertThat(mvc.get().uri("/orders/999999").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("Order 999999 not found");
    }

    // A checkout that has not got its stock yet (or never will), and a draft the clean-up cancelled (step 9.3: its
    // checkout ended with a 503): neither was ever placed, so alice sees neither, in the list or by its id
    @Test
    void ordersThatWereNeverPlacedAreNotShown() {
        Order draft = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        draft.addItem(5, "Clean Code", new BigDecimal("39.90"), 1);
        Long draftId = orders.save(draft).getId();
        Order abandoned = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        abandoned.addItem(5, "Clean Code", new BigDecimal("39.90"), 1);
        abandoned.cancel();
        Long abandonedId = orders.save(abandoned).getId();

        assertThat(mvc.get().uri("/orders").with(user("alice-id", "customer")))
                .bodyJson().extractingPath("$.content[*].id").convertTo(list(Long.class))
                .containsExactly(aliceNewer.getId(), aliceOlder.getId());
        assertThat(mvc.get().uri("/orders/{id}", draftId).with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("Order " + draftId + " not found");
        assertThat(mvc.get().uri("/orders/{id}", abandonedId).with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    // Cancelled AFTER it was placed (its payment page expired): alice did place it, so she still sees it
    @Test
    void anOrderCancelledAfterItWasPlacedIsShown() {
        Order expired = order("alice-id", 5, "Clean Code", "39.90", 1);
        expired.cancel();
        Long expiredId = orders.save(expired).getId();

        assertThat(mvc.get().uri("/orders/{id}", expiredId).with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
    }

    @Test
    void onlyCustomersHaveOrders() {
        assertThat(mvc.get().uri("/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/orders").with(user("bob-id", "admin"))).hasStatus(HttpStatus.FORBIDDEN);
    }

    // A placed order: its stock is reserved and its payment page ready, so it waits for payment (and is shown)
    private static Order order(String customerId, long productId, String name, String price, int quantity) {
        Order order = new Order(customerId, customerId + "@example.com", UUID.randomUUID());
        order.addItem(productId, name, new BigDecimal(price), quantity);
        String sessionId = "cs_test_" + UUID.randomUUID();
        order.awaitPayment(sessionId, "https://checkout.stripe.com/c/pay/" + sessionId);
        return order;
    }
}
