package com.shop.catalog.reservation;

import com.shop.catalog.product.Product;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

// One row of the "stock_reservation" table: this many pieces of one product are held for one order
@Entity
public class StockReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // order-service's id for the order. Just a number here: catalog cannot look the order up
    private long orderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;

    private int quantity;

    @Enumerated(EnumType.STRING)
    private ReservationStatus status;

    private Instant createdAt;

    protected StockReservation() {
    }

    // Every reservation starts as RESERVED
    StockReservation(long orderId, Product product, int quantity) {
        this.orderId = orderId;
        this.product = product;
        this.quantity = quantity;
        this.status = ReservationStatus.RESERVED;
        // Postgres stores microseconds; without truncating, the value in memory would differ from the stored one
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    // The order is paid: the stock stays taken for good. It was already subtracted when it was reserved
    void confirm() {
        moveTo(ReservationStatus.CONFIRMED);
    }

    // The order is cancelled: the stock goes back to the product, available for other customers again.
    // A COMPENSATING action: the reservation was committed long ago and cannot be rolled back, so a new change
    // undoes its effect
    void release() {
        moveTo(ReservationStatus.RELEASED);
        product.addStock(quantity);
    }

    // A change ReservationStatus does not allow fails loudly and changes nothing
    private void moveTo(ReservationStatus next) {
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("Reservation " + id + " of order " + orderId + " cannot go from "
                    + status + " to " + next);
        }
        status = next;
    }

    public long getOrderId() {
        return orderId;
    }

    // Reading the id of a LAZY product does not load the product: Hibernate already knows it (the product_id column)
    public Long getProductId() {
        return product.getId();
    }

    public int getQuantity() {
        return quantity;
    }

    public ReservationStatus getStatus() {
        return status;
    }
}
