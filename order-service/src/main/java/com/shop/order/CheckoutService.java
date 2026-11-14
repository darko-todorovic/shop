package com.shop.order;

import com.shop.order.cart.CartContents;
import com.shop.order.cart.CustomerCart;
import com.shop.order.catalog.NotEnoughStockException;
import com.shop.order.catalog.StockReservationRequest;
import com.shop.order.catalog.StockReservations;
import com.shop.order.event.OrderEvents;
import com.shop.order.event.OrderPlaced;
import com.shop.order.payment.CheckoutSession;
import com.shop.order.payment.CheckoutSessionRequest;
import com.shop.order.payment.PaymentPages;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

// Checkout: turns the customer's cart into an order whose stock is reserved and whose payment page is ready.
// It coordinates things that share NO transaction: cart, catalog and payment (HTTP), order's own database, Kafka.
// So it cannot simply roll everything back; instead every step either works, or leaves a state that is safe and
// can be found later (see the comments below). A preview of sagas (Phase 9).
//
// Deliberately NOT @Transactional: a database transaction held open while waiting for another service would keep a
// connection from the pool busy for seconds; with enough checkouts at once the pool runs dry. Each database step
// below is its own short transaction instead (every repository method runs in one)
@Service
public class CheckoutService {

    private final CustomerCart customerCart;
    private final StockReservations stockReservations;
    private final OrderRepository orderRepository;
    private final PaymentPages paymentPages;
    private final OrderEvents orderEvents;
    private final TransactionTemplate transaction;

    public CheckoutService(CustomerCart customerCart, StockReservations stockReservations,
                           OrderRepository orderRepository, PaymentPages paymentPages, OrderEvents orderEvents,
                           PlatformTransactionManager transactionManager) {
        this.customerCart = customerCart;
        this.stockReservations = stockReservations;
        this.orderRepository = orderRepository;
        this.paymentPages = paymentPages;
        this.orderEvents = orderEvents;
        // A transaction started in code, around steps 5 and 6 only: the whole checkout must not be one transaction
        // (see above), but these two writes must be
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public OrderResponse checkout(String customerId, String customerEmail, UUID idempotencyKey) {
        // 0. Has this checkout attempt been here before? The client sends the same key again when it retries (its
        //    answer got lost, a double click), and the cart may still be full: it is emptied only when cart has
        //    handled OrderPlaced. So without this, every retry would place one more order
        Optional<OrderResponse> earlier = earlierAttempt(customerId, idempotencyKey);
        if (earlier.isPresent()) {
            return earlier.get();
        }

        // 1. What to order: the customer's cart, with catalog's current names and prices (customer's own token).
        //    cart unavailable -> CartUnavailableException, 503; nothing has happened yet
        CartContents cart = customerCart.getContents();
        if (cart.items().isEmpty()) {
            throw new EmptyCartException();
        }

        // 2. A draft (NEW), saved at once (transaction 1: INSERT orders + order_item). From now on the checkout leaves
        //    a trace, and the order has the id that labels its reservation in catalog. The names and prices are
        //    copied: from here on, catalog's changes do not touch this order
        Order order = new Order(customerId, customerEmail, idempotencyKey);
        cart.items().forEach(line ->
                order.addItem(line.productId(), line.name(), line.unitPrice(), line.quantity()));
        try {
            orderRepository.save(order);
        } catch (DataIntegrityViolationException e) {
            // Two requests with the same key at the same moment: both found nothing in step 0, and both got here.
            // The database's unique constraint (customer_id, idempotency_key) let only the first INSERT through.
            // So look again: the other request's order is there now, and step 0's rules apply (its draft -> 409).
            // Still nothing: the INSERT failed for another reason, a bug, which stays a 500
            return earlierAttempt(customerId, idempotencyKey).orElseThrow(() -> e);
        }

        // 3. Reserve the stock, with order-service's own token. No transaction is open while waiting for catalog
        try {
            stockReservations.reserve(order.getId(), order.getItems().stream()
                    .map(item -> new StockReservationRequest.Item(item.getProductId(), item.getQuantity()))
                    .toList());
        } catch (NotEnoughStockException e) {
            // A definite "no": catalog reserved nothing. The draft never became an order, so it goes
            // (transaction 2: DELETE order_item + orders), and the customer gets 409 with the missing products
            orderRepository.delete(order);
            throw e;
        }
        // CatalogUnavailableException is NOT caught: the draft stays NEW and the customer gets 503. After a timeout,
        // catalog may have reserved the stock and only its answer got lost, so deleting the draft could leave stock
        // held for nobody. The draft is the trace a clean-up job needs (step 9.3): it cancels old drafts, and catalog
        // releases whatever it reserved for them, which makes the 503 true: this checkout did not happen

        // 4. The stock is held: the payment page, from payment-service (order-service's own token). payment keeps one
        //    page per order and asks Stripe for it; the customer sees these lines and this total on Stripe's page
        CheckoutSession page = paymentPages.open(order.getId(), order.getItems().stream()
                .map(item -> new CheckoutSessionRequest.Item(item.getProductName(), item.getUnitPrice(),
                        item.getQuantity()))
                .toList());
        // PaymentUnavailableException is NOT caught either, for the same reason as catalog's: the draft stays NEW, with
        // its stock reserved, and the customer gets 503. payment (or Stripe) may have created the page and only the
        // answer got lost; the customer never saw it, so it expires unpaid. The clean-up (step 9.3) cancels the draft,
        // and catalog releases the stock

        // 5. + 6. In ONE transaction (transaction 3), so they happen together or not at all (step 10.1):
        //    5. The draft becomes an order, waiting for its payment on that page
        //       (UPDATE orders SET status = 'PENDING_PAYMENT', payment_session_id, checkout_url)
        //    6. Tell whoever is interested that the order was placed: cart empties itself (step 7.3). An event, not an
        //       HTTP call to cart: order does not know who listens, and does not wait for them. Recorded in the outbox
        //       (INSERT INTO outbox_event); OutboxRelay sends it to Kafka a moment later, also if Kafka is away now
        order.awaitPayment(page.sessionId(), page.checkoutUrl());
        transaction.executeWithoutResult(status -> {
            orderRepository.save(order);
            orderEvents.publish(new OrderPlaced(order.getId(), customerId, order.getItems().stream()
                    .map(item -> new OrderPlaced.Item(item.getProductId(), item.getQuantity()))
                    .toList()));
        });
        return OrderResponse.from(order);
    }

    // This customer's earlier checkout with this key: none (empty), still a draft (the first request is running right
    // now, or it ended with a 503 and step 9.3 cleans that draft up; a second checkout for it could reserve the stock
    // twice -> CheckoutInProgressException, 409), a draft the clean-up has cancelled (that attempt is over for good;
    // its key cannot start another one -> CheckoutAbandonedException, 409), or already placed (the same answer as the
    // first time: nothing is reserved or published again)
    private Optional<OrderResponse> earlierAttempt(String customerId, UUID idempotencyKey) {
        Optional<Order> earlier = orderRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
        if (earlier.isPresent() && earlier.get().getStatus() == OrderStatus.NEW) {
            throw new CheckoutInProgressException();
        }
        if (earlier.isPresent() && earlier.get().getPlacedAt() == null) {
            throw new CheckoutAbandonedException();
        }
        return earlier.map(OrderResponse::from);
    }
}
