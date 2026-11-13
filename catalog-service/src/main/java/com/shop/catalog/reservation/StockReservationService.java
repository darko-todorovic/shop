package com.shop.catalog.reservation;

import com.shop.catalog.error.BadRequestException;
import com.shop.catalog.product.Product;
import com.shop.catalog.product.ProductRepository;
import com.shop.catalog.product.StockChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StockReservationService {

    private static final Logger log = LoggerFactory.getLogger(StockReservationService.class);

    private final StockReservationRepository reservationRepository;
    private final ProductRepository productRepository;
    private final ApplicationEventPublisher events;

    public StockReservationService(StockReservationRepository reservationRepository,
                                   ProductRepository productRepository, ApplicationEventPublisher events) {
        this.reservationRepository = reservationRepository;
        this.productRepository = productRepository;
        this.events = events;
    }

    // All or nothing, in ONE transaction: either every product of the order is reserved, or none is.
    // NOT safe yet when two orders want the last pieces at the same moment: step 6.4b
    @Transactional
    public ReservationResponse reserve(ReservationRequest request) {
        long orderId = request.orderId();
        checkEachProductOnce(request.items());

        // The same order again: order-service repeats its request when it got no answer (a timeout), although the
        // first one may have worked. Reserve only once, and answer with what is already reserved
        List<StockReservation> existing = reservationRepository.findByOrderIdOrderById(orderId);
        if (!existing.isEmpty()) {
            return ReservationResponse.from(orderId, existing);
        }

        // All products in ONE query (where id in (...)), not one query per item
        Map<Long, Product> products = productRepository.findAllById(
                        request.items().stream().map(ReservationRequest.Item::productId).toList())
                .stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<OutOfStockException.Shortage> shortages = new ArrayList<>();
        List<StockReservation> reserved = new ArrayList<>();
        for (ReservationRequest.Item item : request.items()) {
            Product product = products.get(item.productId());
            int available = (product == null) ? 0 : product.getStock();
            if (available < item.quantity()) {
                // Keep going: the answer lists EVERY missing product, not only the first one
                shortages.add(new OutOfStockException.Shortage(item.productId(), item.quantity(), available));
                continue;
            }
            product.removeStock(item.quantity());
            reserved.add(reservationRepository.save(new StockReservation(orderId, product, item.quantity())));
            // Its cached copy shows the old stock. The listener runs only after the commit
            events.publishEvent(new StockChangedEvent(product.getId()));
        }

        // Some products may already be subtracted and their rows inserted above. Throwing rolls the whole
        // transaction back: the database forgets all of it, and the events above are never delivered
        if (!shortages.isEmpty()) {
            throw new OutOfStockException(orderId, shortages);
        }
        return ReservationResponse.from(orderId, reserved);
    }

    // The order was paid (OrderPaid, step 9.2): its reservations become final. The stock was subtracted when it was
    // reserved, so nothing else changes. All rows of an order move together, as they were created together.
    // Kafka may deliver OrderPaid again: rows that are already CONFIRMED have seen it, and nothing happens
    @Transactional
    public void confirm(long orderId) {
        List<StockReservation> reservations = reservationRepository.findByOrderIdOrderById(orderId);
        if (reservations.isEmpty()) {
            // Checkout reserves before the payment page exists, so a paid order always has reservations
            throw new IllegalStateException("Order " + orderId + " was paid, but has no stock reservations");
        }
        if (allAre(reservations, ReservationStatus.CONFIRMED)) {
            log.info("Stock of order {} is already confirmed: OrderPaid was delivered again, nothing to do", orderId);
            return;
        }
        reservations.forEach(StockReservation::confirm); // RELEASED: IllegalStateException
        log.info("Stock of order {} confirmed ({} products)", orderId, reservations.size());
    }

    // The order was cancelled (OrderCancelled, step 9.2): every reserved piece goes back to its product, and the
    // products' cached copies are evicted after the commit (they show the old stock)
    @Transactional
    public void release(long orderId) {
        List<StockReservation> reservations = reservationRepository.findByOrderIdOrderById(orderId);
        if (reservations.isEmpty()) {
            // Not an error: an order can be cancelled before anything was reserved for it (a draft whose reservation
            // failed, cleaned up in step 9.3)
            log.info("Order {} was cancelled without stock reservations: nothing to release", orderId);
            return;
        }
        if (allAre(reservations, ReservationStatus.RELEASED)) {
            log.info("Stock of order {} is already released: OrderCancelled was delivered again, nothing to do",
                    orderId);
            return;
        }
        for (StockReservation reservation : reservations) {
            reservation.release(); // CONFIRMED: IllegalStateException
            events.publishEvent(new StockChangedEvent(reservation.getProductId()));
        }
        log.info("Stock of order {} released ({} products)", orderId, reservations.size());
    }

    private static boolean allAre(List<StockReservation> reservations, ReservationStatus status) {
        return reservations.stream().allMatch(reservation -> reservation.getStatus() == status);
    }

    // order-service sends one line per product (a cart has one line per product). The same product twice is a bug
    // on its side, and would break the UNIQUE (order_id, product_id) of the table
    private static void checkEachProductOnce(List<ReservationRequest.Item> items) {
        Set<Long> seen = new HashSet<>();
        for (ReservationRequest.Item item : items) {
            if (!seen.add(item.productId())) {
                throw new BadRequestException("Product " + item.productId() + " appears more than once");
            }
        }
    }
}
