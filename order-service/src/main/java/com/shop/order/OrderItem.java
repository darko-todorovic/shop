package com.shop.order;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

import java.math.BigDecimal;

// One row of the "order_item" table: one product in an order, with the name and price it had when it was bought.
// Part of the Order aggregate: only Order creates items (the constructor is not public)
@Entity
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // The order this item belongs to: the order_id column. LAZY: the order is loaded only when first used
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;

    private long productId;

    private String productName;

    private BigDecimal unitPrice;

    private int quantity;

    protected OrderItem() {
    }

    OrderItem(Order order, long productId, String productName, BigDecimal unitPrice, int quantity) {
        this.order = order;
        this.productId = productId;
        this.productName = productName;
        // Always 2 decimals, like NUMERIC(10, 2): 39.9 becomes 39.90. A price with more decimals (39.905) throws
        // instead of being rounded: money is never rounded silently
        this.unitPrice = unitPrice.setScale(2);
        this.quantity = quantity;
    }

    // Not stored: always unitPrice x quantity, so it cannot disagree with them. 2 decimals x 0 decimals = 2 decimals
    public BigDecimal getLineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }

    public Long getId() {
        return id;
    }

    public long getProductId() {
        return productId;
    }

    public String getProductName() {
        return productName;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public int getQuantity() {
        return quantity;
    }
}
