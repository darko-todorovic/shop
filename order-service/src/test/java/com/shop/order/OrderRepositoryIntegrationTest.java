package com.shop.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

// The Order aggregate against a real PostgreSQL: the entities match the Flyway tables, and the items travel with
// their order. Each test looks only at its own order, so nothing has to be cleaned up between tests
@IntegrationTest
class OrderRepositoryIntegrationTest {

    @Autowired
    OrderRepository orders;

    // Plain SQL, to look at the rows themselves instead of what Hibernate makes of them
    @Autowired
    JdbcClient jdbc;

    // Runs code in a transaction of its own (what @Transactional does for a service method)
    @Autowired
    TransactionTemplate transaction;

    @Test
    void savingAnOrderSavesItsItemsToo() {
        Order saved = orders.save(aliceOrder());

        assertThat(jdbc.sql("select status, total from orders where id = ?")
                .param(saved.getId()).query().singleRow())
                .containsEntry("status", "NEW") // the name, not a number
                .containsEntry("total", new BigDecimal("138.80"));
        // Two rows, although we only saved the order: cascade saved the items
        assertThat(jdbc.sql("""
                        select product_id || ' ' || product_name || ' ' || unit_price || ' x' || quantity
                        from order_item where order_id = ? order by id""")
                .param(saved.getId()).query(String.class).list())
                .containsExactly("5 Clean Code 39.90 x2", "6 Chess Set 59.00 x1");
    }

    @Test
    void readsAnOrderBackWithItsItems() {
        Order order = aliceOrder();
        Long id = orders.save(order).getId();

        // A new transaction, so a fresh persistence context: the order really comes from the database, not from
        // memory. The checks run inside it because the items are LAZY: loading them needs the open session
        transaction.executeWithoutResult(status -> {
            Order loaded = orders.findById(id).orElseThrow();

            assertThat(loaded).isNotSameAs(order);
            assertThat(loaded.getCustomerId()).isEqualTo("alice-id");
            assertThat(loaded.getStatus()).isEqualTo(OrderStatus.NEW);
            assertThat(loaded.getTotal()).isEqualTo(new BigDecimal("138.80"));
            assertThat(loaded.getCreatedAt()).isEqualTo(order.getCreatedAt());
            assertThat(loaded.getItems())
                    .extracting(OrderItem::getProductId, OrderItem::getProductName, OrderItem::getUnitPrice,
                            OrderItem::getQuantity)
                    .containsExactly(
                            tuple(5L, "Clean Code", new BigDecimal("39.90"), 2),
                            tuple(6L, "Chess Set", new BigDecimal("59.00"), 1));
        });
    }

    private static Order aliceOrder() {
        Order order = new Order("alice-id", UUID.randomUUID());
        order.addItem(5, "Clean Code", new BigDecimal("39.90"), 2);
        order.addItem(6, "Chess Set", new BigDecimal("59.00"), 1);
        return order;
    }
}
