package com.shop.payment.webhook;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

// A Stripe event payment has handled (table stripe_event): its id means "this event is done"
@Entity
@Table(name = "stripe_event")
class StripeEvent implements Persistable<String> {

    // Stripe's id (evt_...), not one we generate
    @Id
    private String id;

    private String type;

    private Instant receivedAt;

    protected StripeEvent() {
    }

    StripeEvent(String id, String type) {
        this.id = id;
        this.type = type;
        this.receivedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    @Override
    public String getId() {
        return id;
    }

    // Spring Data's save() normally sees from a missing id that a row is new. Our id is Stripe's and is always set,
    // so save() would MERGE instead: SELECT, then INSERT, or UPDATE when the id exists, quietly overwriting a handled
    // event. A StripeEvent is only ever created for an event that is new to us, so: always new. save() then INSERTs,
    // and the same id a second time fails on the primary key instead of being overwritten
    @Override
    public boolean isNew() {
        return true;
    }
}
