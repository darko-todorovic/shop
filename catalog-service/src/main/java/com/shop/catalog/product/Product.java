package com.shop.catalog.product;

import com.shop.catalog.category.Category;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

// One row of the "product" table
@Entity
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    private String description;

    private BigDecimal price;

    private int stock;

    // Many products belong to one category. LAZY: the category is loaded only when we first use it
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;

    private Instant createdAt;

    // Optimistic locking: Hibernate adds "and version = <the version we read>" to every UPDATE of this product and
    // raises the version by one. When two transactions read the same version and both change the product (two
    // reservations of the last piece), the second UPDATE finds no row: its commit fails with
    // ObjectOptimisticLockingFailureException instead of overwriting the first one's stock (a "lost update").
    // "Optimistic": nothing is locked while reading; a conflict is detected only when writing. No getter, no setter:
    // only Hibernate touches it
    @Version
    private long version;

    protected Product() {
    }

    public Product(String name, String description, BigDecimal price, int stock, Category category) {
        this.name = name;
        this.description = description;
        this.price = price.setScale(2); // always 2 decimals, like NUMERIC(10, 2): 1 becomes 1.00
        this.stock = stock;
        this.category = category;
        // Postgres stores microseconds; without truncating, the value in memory would differ from the stored one
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    // All fields a client may change, in one method: a product is never left half-updated
    public void update(String name, String description, BigDecimal price, int stock, Category category) {
        this.name = name;
        this.description = description;
        this.price = price.setScale(2); // always 2 decimals, like NUMERIC(10, 2): 1 becomes 1.00
        this.stock = stock;
        this.category = category;
    }

    // Takes stock away for a reservation. The caller checks the stock first and reports a shortage to its client;
    // this check only stops a bug from ever making the stock negative
    public void removeStock(int quantity) {
        if (quantity > stock) {
            throw new IllegalStateException("Product " + id + " has only " + stock + " in stock, not " + quantity);
        }
        stock -= quantity;
    }

    // Gives back the stock of a released reservation (its order was cancelled, step 9.2)
    public void addStock(int quantity) {
        stock += quantity;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public int getStock() {
        return stock;
    }

    public Category getCategory() {
        return category;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
