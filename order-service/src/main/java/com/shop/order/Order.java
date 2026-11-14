package com.shop.order;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

// One row of the "orders" table, together with its items: an AGGREGATE. The order is its root, and the only way in.
// Items are added through addItem(), never on their own (there is no OrderItemRepository), so the order can keep its
// rules: the total always matches the items. Saving the order saves its items too (cascade)
@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String customerId;

    // Where the order confirmation goes (V7): copied from the customer's token at checkout. May be empty
    private String customerEmail;

    // The client's key for this checkout attempt (Idempotency-Key header): the same key again finds this order
    // instead of placing another. Unique per customer in the database. Never changes (updatable = false)
    @Column(updatable = false)
    private UUID idempotencyKey;

    // Stored as the constant's name ("PENDING_PAYMENT"). The default, ORDINAL, would store its position (0, 1, 2),
    // and adding a constant in the middle later would silently change the meaning of every existing row
    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    private BigDecimal total;

    private Instant createdAt;

    // When the draft became a real order (awaitPayment). Empty for drafts, also for a draft cancelled before it was
    // placed: such an order never existed for its customer
    private Instant placedAt;

    // The payment page from payment-service (Stripe's id for it, and where the customer pays). Empty for a draft
    private String paymentSessionId;

    private String checkoutUrl;

    // Optimistic locking (V5): an UPDATE based on an old copy of this order fails with
    // ObjectOptimisticLockingFailureException instead of overwriting a newer change (the clean-up job and the payment
    // listener both cancelling one draft). Hibernate sets and raises it; our code never touches it
    @Version
    private long version;

    // One order has many items; OrderItem.order owns the foreign key (mappedBy).
    // cascade ALL: saving or deleting the order does the same to its items.
    // orphanRemoval: an item taken out of this list is deleted from the table, it cannot exist without its order.
    // LAZY (the default for collections): the items are loaded only when the list is first used.
    // @OrderBy: loaded in the order they were added (ascending id). Without it, the database may return them in any order
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {
    }

    // Every order starts as a draft (NEW), without items
    public Order(String customerId, String customerEmail, UUID idempotencyKey) {
        this.customerId = customerId;
        this.customerEmail = customerEmail;
        this.idempotencyKey = idempotencyKey;
        this.status = OrderStatus.NEW;
        this.total = BigDecimal.ZERO.setScale(2); // 0.00, the same 2 decimals as the column
        // Postgres stores microseconds; without truncating, the value in memory would differ from the stored one
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    // The product's name and price are copied from catalog at checkout and never change afterwards
    public void addItem(long productId, String productName, BigDecimal unitPrice, int quantity) {
        OrderItem item = new OrderItem(this, productId, productName, unitPrice, quantity);
        items.add(item);
        total = total.add(item.getLineTotal());
    }

    // catalog has reserved the stock and payment has created the page: the draft becomes a real order, waiting for
    // its payment there
    public void awaitPayment(String paymentSessionId, String checkoutUrl) {
        moveTo(OrderStatus.PENDING_PAYMENT);
        this.paymentSessionId = paymentSessionId;
        this.checkoutUrl = checkoutUrl;
        this.placedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    // Stripe has confirmed the payment (payment-service's PaymentSucceeded event)
    public void markPaid() {
        moveTo(OrderStatus.PAID);
    }

    // The order will never be paid: its payment page expired (PaymentFailed), or it is a draft nobody finished
    // (step 9.3). Its reserved stock is then released in catalog (step 9.2)
    public void cancel() {
        moveTo(OrderStatus.CANCELLED);
    }

    // Every change of status goes through here, so OrderStatus.canMoveTo is the one place that decides. A change it
    // does not allow fails loudly and changes nothing: called by checkout it is a bug; caused by an event it means
    // the event does not fit the order (paid after it was cancelled?), and someone has to look at it
    private void moveTo(OrderStatus next) {
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("Order " + id + " cannot go from " + status + " to " + next);
        }
        status = next;
    }

    public Long getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getPaymentSessionId() {
        return paymentSessionId;
    }

    public String getCheckoutUrl() {
        return checkoutUrl;
    }

    // Read-only for everyone else: changing the list from outside would skip addItem() and leave a wrong total
    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }
}
