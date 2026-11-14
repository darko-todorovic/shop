package com.shop.order;

import com.shop.order.cart.CartContents;
import com.shop.order.cart.CartLine;
import com.shop.order.cart.CartUnavailableException;
import com.shop.order.cart.CustomerCart;
import com.shop.order.catalog.CatalogUnavailableException;
import com.shop.order.catalog.NotEnoughStockException;
import com.shop.order.catalog.StockReservationRequest;
import com.shop.order.catalog.StockReservations;
import com.shop.order.event.OrderEvents;
import com.shop.order.event.OrderPlaced;
import com.shop.order.payment.CheckoutSession;
import com.shop.order.payment.CheckoutSessionRequest;
import com.shop.order.payment.PaymentPages;
import com.shop.order.payment.PaymentUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static com.shop.order.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Checkout's coordination: for each way it can go, which answer the customer gets and what stays in the database.
// The real controller, service and Postgres; only cart, catalog and payment are replaced, by Mockito mocks of their
// adapters (CustomerCart, StockReservations, PaymentPages), so every answer, failures included, comes on demand.
// Kafka's adapter (OrderEvents) is a mock too: the tests check WHETHER an event is published and what is in it.
// The real HTTP calls to the services are in CheckoutApiIntegrationTest, with WireMock
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CheckoutIntegrationTest {

    private static final CartLine SPRING_IN_ACTION = new CartLine(5L, "Spring in Action", new BigDecimal("44.99"), 3);
    private static final CartLine KAFKA_BOOK = new CartLine(6L, "Kafka: The Definitive Guide", new BigDecimal("42.50"), 1);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    OrderRepository orders;

    @MockitoBean
    CustomerCart customerCart;

    @MockitoBean
    StockReservations stockReservations;

    @MockitoBean
    PaymentPages paymentPages;

    @MockitoBean
    OrderEvents orderEvents;

    @BeforeEach
    void setUp() {
        orders.deleteAll();
        // payment answers with a page of its own for every order (the session id is UNIQUE in the orders table)
        when(paymentPages.open(anyLong(), anyList())).thenAnswer(invocation -> {
            long orderId = invocation.getArgument(0);
            return new CheckoutSession(orderId, "cs_test_" + orderId,
                    "https://checkout.stripe.com/c/pay/cs_test_" + orderId);
        });
    }

    @Test
    void placesAnOrderFromTheCart() {
        cartContains(SPRING_IN_ACTION, KAFKA_BOOK);

        MvcTestResult result = checkout();

        // 3 x 44.99 + 42.50 = 177.47
        assertThat(result)
                .hasStatus(HttpStatus.CREATED)
                .bodyJson().isLenientlyEqualTo("""
                        {"status": "PENDING_PAYMENT", "total": 177.47,
                         "items": [
                           {"productId": 5, "name": "Spring in Action", "unitPrice": 44.99, "quantity": 3,
                            "lineTotal": 134.97},
                           {"productId": 6, "name": "Kafka: The Definitive Guide", "unitPrice": 42.50, "quantity": 1,
                            "lineTotal": 42.50}
                         ]}
                        """);
        Order placed = theOnlyOrder();
        assertThat(placed.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("http://localhost/orders/" + placed.getId());
        // The reservation is labeled with the order's id, and asks for exactly the cart's quantities
        verify(stockReservations).reserve(placed.getId(), List.of(
                new StockReservationRequest.Item(5L, 3), new StockReservationRequest.Item(6L, 1)));
        // The payment page: for this order, with the lines the customer sees on Stripe's page. Its address is in the
        // answer, and the order keeps the page
        verify(paymentPages).open(placed.getId(), List.of(
                new CheckoutSessionRequest.Item("Spring in Action", new BigDecimal("44.99"), 3),
                new CheckoutSessionRequest.Item("Kafka: The Definitive Guide", new BigDecimal("42.50"), 1)));
        assertThat(result).bodyJson().extractingPath("$.checkoutUrl")
                .isEqualTo("https://checkout.stripe.com/c/pay/cs_test_" + placed.getId());
        assertThat(placed.getPaymentSessionId()).isEqualTo("cs_test_" + placed.getId());
        // One OrderPlaced: which order, whose, and which products in which quantities
        ArgumentCaptor<OrderPlaced> event = ArgumentCaptor.forClass(OrderPlaced.class);
        verify(orderEvents).publish(event.capture());
        assertThat(event.getValue().orderId()).isEqualTo(placed.getId());
        assertThat(event.getValue().customerId()).isEqualTo("alice-id");
        assertThat(event.getValue().items()).containsExactly(new OrderPlaced.Item(5L, 3), new OrderPlaced.Item(6L, 1));
        assertThat(event.getValue().eventId()).isNotNull();
    }

    @Test
    void anEmptyCartIsRejected() {
        cartContains();

        assertThat(checkout())
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail").isEqualTo("Your cart is empty");

        assertThat(orders.count()).isZero();
        verifyNoInteractions(stockReservations, paymentPages, orderEvents);
    }

    // A definite "no" from catalog: it reserved nothing. The draft was saved (it needed an id for the reservation),
    // and is deleted again: no order is left behind
    @Test
    void notEnoughStockLeavesNoOrderBehind() {
        cartContains(SPRING_IN_ACTION);
        doThrow(new NotEnoughStockException(List.of(new NotEnoughStockException.Shortage(5L, 3, 1))))
                .when(stockReservations).reserve(anyLong(), any());

        assertThat(checkout())
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().isLenientlyEqualTo("""
                        {"detail": "Some products are not available in the requested quantity",
                         "shortages": [{"productId": 5, "requested": 3, "available": 1}]}
                        """);

        verify(stockReservations).reserve(anyLong(), any());
        assertThat(orders.count()).isZero();
        verifyNoInteractions(paymentPages, orderEvents);
    }

    // No clear answer from catalog: it may have reserved the stock. The draft stays as the trace of an unfinished
    // checkout, but the customer does not see it
    @Test
    void whenCatalogDoesNotAnswerTheDraftStays() {
        cartContains(SPRING_IN_ACTION);
        doThrow(new CatalogUnavailableException(new ResourceAccessException("I/O error: Read timed out")))
                .when(stockReservations).reserve(anyLong(), any());

        assertThat(checkout())
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Checkout is temporarily unavailable, please try again later");

        assertThat(theOnlyOrder().getStatus()).isEqualTo(OrderStatus.NEW);
        assertThat(mvc.get().uri("/orders").with(user("alice-id", "customer")))
                .bodyJson().extractingPath("$.content").asArray().isEmpty();
        verifyNoInteractions(paymentPages, orderEvents);
    }

    // The stock is reserved, but payment does not answer (or Stripe is down): the same as for catalog. The draft
    // stays NEW with its reservation, the customer gets 503 and sees no order; the clean-up (step 9.3) cancels the
    // draft and catalog releases the stock
    @Test
    void whenPaymentDoesNotAnswerTheDraftStays() {
        cartContains(SPRING_IN_ACTION);
        when(paymentPages.open(anyLong(), anyList()))
                .thenThrow(new PaymentUnavailableException(new ResourceAccessException("I/O error: Read timed out")));

        assertThat(checkout())
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Checkout is temporarily unavailable, please try again later");

        Order draft = theOnlyOrder();
        assertThat(draft.getStatus()).isEqualTo(OrderStatus.NEW);
        assertThat(draft.getPaymentSessionId()).isNull();
        verify(stockReservations).reserve(anyLong(), any());
        verifyNoInteractions(orderEvents);
    }

    // The first step fails: nothing was saved, nothing reserved
    @Test
    void whenCartDoesNotAnswerNothingHappens() {
        when(customerCart.getContents())
                .thenThrow(new CartUnavailableException(new ResourceAccessException("I/O error: Connection refused")));

        assertThat(checkout()).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        assertThat(orders.count()).isZero();
        verifyNoInteractions(stockReservations, paymentPages, orderEvents);
    }

    @Test
    void onlyCustomersCanCheckOut() {
        assertThat(mvc.post().uri("/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/orders").with(user("bob-id", "admin"))).hasStatus(HttpStatus.FORBIDDEN);

        verifyNoInteractions(customerCart);
    }

    // A retry of the same checkout attempt (same key), for example after alice's first answer got lost: the order
    // that was placed comes back, and nothing happens twice. The cart is not even read again, and it still holds
    // the products here (emptying it is cart's job, after OrderPlaced)
    @Test
    void theSameKeyAgainGivesTheSameOrder() {
        cartContains(SPRING_IN_ACTION);
        UUID key = UUID.randomUUID();

        MvcTestResult first = checkout(key);
        MvcTestResult second = checkout(key);

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(second).hasStatus(HttpStatus.CREATED);
        assertThat(second.getResponse().getHeader("Location")).isEqualTo(first.getResponse().getHeader("Location"));
        assertThat(second).bodyJson().extractingPath("$.id").isEqualTo(theOnlyOrder().getId().intValue());
        // The same page to pay on, and payment was not asked again
        assertThat(second).bodyJson().extractingPath("$.checkoutUrl")
                .isEqualTo("https://checkout.stripe.com/c/pay/cs_test_" + theOnlyOrder().getId());
        verify(customerCart, times(1)).getContents();
        verify(stockReservations, times(1)).reserve(anyLong(), any());
        verify(paymentPages, times(1)).open(anyLong(), anyList());
        verify(orderEvents, times(1)).publish(any(OrderPlaced.class));
    }

    // The key of an attempt that is still a draft: its first request is running right now (a double click).
    // A second checkout for it could reserve the stock twice, so it does not even start
    @Test
    void aKeyWhoseCheckoutIsStillADraftIsAConflict() {
        UUID key = UUID.randomUUID();
        orders.save(new Order("alice-id", "alice@example.com", key));

        assertThat(checkout(key))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("This checkout is still in progress, please wait a moment");

        verifyNoInteractions(customerCart, stockReservations, paymentPages, orderEvents);
    }

    // The key of an attempt whose draft the clean-up has cancelled (step 9.3). Waiting will not help: that attempt is
    // over, and nothing starts again with its key. The client checks out again with a new key
    @Test
    void aKeyWhoseCheckoutWasAbandonedIsAConflict() {
        UUID key = UUID.randomUUID();
        Order abandoned = new Order("alice-id", "alice@example.com", key);
        abandoned.cancel();
        orders.save(abandoned);

        assertThat(checkout(key))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("This checkout did not go through and was cancelled, please check out again");

        verifyNoInteractions(customerCart, stockReservations, paymentPages, orderEvents);
    }

    // Two requests with the same key at the very same moment (a double click that reaches two server threads): both
    // find no order in step 0. The mocked cart makes each request wait until the other one has got there too, so
    // this happens every time, not only by luck. Then both insert their draft, and the database lets one through.
    // The slower request gets 409 if the faster one is still a draft, or the same order (201) if it is already
    // placed: both are right. What matters: one order, reserved once, published once, and no 500
    @Test
    void twoRequestsWithTheSameKeyAtOnceGiveOneOrder() {
        CyclicBarrier bothPastStepZero = new CyclicBarrier(2);
        when(customerCart.getContents()).thenAnswer(invocation -> {
            bothPastStepZero.await(5, TimeUnit.SECONDS);
            return new CartContents(List.of(SPRING_IN_ACTION));
        });
        UUID key = UUID.randomUUID();

        // Two threads, like the two Tomcat threads that would serve the two requests
        CompletableFuture<MvcTestResult> first = CompletableFuture.supplyAsync(() -> checkout(key));
        CompletableFuture<MvcTestResult> second = CompletableFuture.supplyAsync(() -> checkout(key));

        assertThat(List.of(first.join(), second.join()))
                .extracting(result -> result.getResponse().getStatus())
                .contains(201)
                .allMatch(status -> status == 201 || status == 409);
        assertThat(theOnlyOrder().getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        verify(stockReservations, times(1)).reserve(anyLong(), any());
        verify(paymentPages, times(1)).open(anyLong(), anyList());
        verify(orderEvents, times(1)).publish(any(OrderPlaced.class));
    }

    // A key is unique per customer: carol happening to use alice's key is simply another checkout
    @Test
    void theSameKeyFromAnotherCustomerIsAnotherCheckout() {
        cartContains(SPRING_IN_ACTION);
        UUID key = UUID.randomUUID();

        assertThat(checkout(key)).hasStatus(HttpStatus.CREATED);
        assertThat(mvc.post().uri("/orders").with(user("carol-id", "customer")).header("Idempotency-Key", key))
                .hasStatus(HttpStatus.CREATED);

        assertThat(orders.findAll()).extracting(Order::getCustomerId).containsExactlyInAnyOrder("alice-id", "carol-id");
    }

    // Without a key there would be no protection against a double click, so the header is required
    @Test
    void checkoutNeedsAnIdempotencyKey() {
        assertThat(mvc.post().uri("/orders").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.detail").isEqualTo("Required header 'Idempotency-Key' is not present.");
        assertThat(mvc.post().uri("/orders").with(user("alice-id", "customer")).header("Idempotency-Key", "twice"))
                .hasStatus(HttpStatus.BAD_REQUEST);

        verifyNoInteractions(customerCart);
    }

    private void cartContains(CartLine... lines) {
        when(customerCart.getContents()).thenReturn(new CartContents(List.of(lines)));
    }

    // A new checkout attempt: alice's client makes a new key for it
    private MvcTestResult checkout() {
        return checkout(UUID.randomUUID());
    }

    private MvcTestResult checkout(UUID idempotencyKey) {
        return mvc.post().uri("/orders").with(user("alice-id", "customer"))
                .header("Idempotency-Key", idempotencyKey).exchange();
    }

    private Order theOnlyOrder() {
        List<Order> all = orders.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.getFirst().getCustomerId()).isEqualTo("alice-id");
        return all.getFirst();
    }
}
