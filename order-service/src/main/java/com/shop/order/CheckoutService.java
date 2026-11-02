package com.shop.order;

import com.shop.order.cart.CartContents;
import com.shop.order.cart.CustomerCart;
import com.shop.order.catalog.NotEnoughStockException;
import com.shop.order.catalog.StockReservationRequest;
import com.shop.order.catalog.StockReservations;
import com.shop.order.event.OrderEvents;
import com.shop.order.event.OrderPlaced;
import org.springframework.stereotype.Service;

// Checkout: turns the customer's cart into an order whose stock is reserved.
// It coordinates three things that share NO transaction: cart (HTTP), order's own database, catalog (HTTP).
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
    private final OrderEvents orderEvents;

    public CheckoutService(CustomerCart customerCart, StockReservations stockReservations,
                           OrderRepository orderRepository, OrderEvents orderEvents) {
        this.customerCart = customerCart;
        this.stockReservations = stockReservations;
        this.orderRepository = orderRepository;
        this.orderEvents = orderEvents;
    }

    public OrderResponse checkout(String customerId) {
        // 1. What to order: the customer's cart, with catalog's current names and prices (customer's own token).
        //    cart unavailable -> CartUnavailableException, 503; nothing has happened yet
        CartContents cart = customerCart.getContents();
        if (cart.items().isEmpty()) {
            throw new EmptyCartException();
        }

        // 2. A draft (NEW), saved at once (transaction 1: INSERT orders + order_item). From now on the checkout leaves
        //    a trace, and the order has the id that labels its reservation in catalog. The names and prices are
        //    copied: from here on, catalog's changes do not touch this order
        Order order = new Order(customerId);
        cart.items().forEach(line ->
                order.addItem(line.productId(), line.name(), line.unitPrice(), line.quantity()));
        orderRepository.save(order);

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

        // 4. The stock is held: the draft becomes an order, waiting for its payment
        //    (transaction 3: UPDATE orders SET status = 'PENDING_PAYMENT')
        order.stockReserved();
        orderRepository.save(order);

        // 5. Tell whoever is interested that the order was placed: cart empties itself (step 7.3). An event in Kafka,
        //    not an HTTP call to cart: order does not know who listens, and does not wait for them
        orderEvents.publish(new OrderPlaced(order.getId(), customerId, order.getItems().stream()
                .map(item -> new OrderPlaced.Item(item.getProductId(), item.getQuantity()))
                .toList()));
        return OrderResponse.from(order);
    }
}
