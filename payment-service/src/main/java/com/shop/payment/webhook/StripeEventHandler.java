package com.shop.payment.webhook;

import com.shop.payment.Payment;
import com.shop.payment.PaymentRepository;
import com.shop.payment.event.PaymentEvents;
import com.shop.payment.event.PaymentFailed;
import com.shop.payment.event.PaymentSucceeded;
import com.stripe.model.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;

// What a (genuine, already checked) Stripe event does to our payments, at most once per event
@Service
class StripeEventHandler {

    private static final Logger log = LoggerFactory.getLogger(StripeEventHandler.class);

    private final StripeEventRepository handledEvents;
    private final PaymentRepository payments;
    private final PaymentEvents paymentEvents;
    private final JsonMapper json;

    StripeEventHandler(StripeEventRepository handledEvents, PaymentRepository payments, PaymentEvents paymentEvents,
                       JsonMapper json) {
        this.handledEvents = handledEvents;
        this.payments = payments;
        this.paymentEvents = paymentEvents;
        this.json = json;
    }

    // ONE transaction for all of it: the payment's new status and the event's id in stripe_event are committed
    // together, or (on any error) neither. So an event is never "handled" without its change, nor changed twice.
    // A payment loaded here is watched by Hibernate: changing its status is enough, the UPDATE comes at the commit.
    // The payment's own event (PaymentSucceeded, PaymentFailed) is published BEFORE the commit, and Kafka's
    // confirmation is awaited: if Kafka does not confirm, the exception rolls everything back, Stripe gets a 503 and
    // sends this event again later. The opposite order of failures remains: Kafka confirmed, then the commit fails.
    // Then our event is out but the change is not saved; Stripe sends its event again, and ours is published a
    // second time, with the same eventId. Consumers must recognise such a repeat (order: a PAID order stays PAID).
    // The transactional outbox (step 10.2) closes that gap
    // Two deliveries of the same event at the very same moment: both see no row, and the second INSERT into
    // stripe_event fails on the primary key at its commit, rolling its change back. Its answer is a 500, Stripe sends
    // the event once more, and then it is "already handled"
    @Transactional
    public void handle(Event event) {
        if (handledEvents.existsById(event.getId())) {
            // Stripe delivers at least once: a repeat of an event we have handled. Acknowledged, nothing else
            log.info("Stripe event {} was already handled, ignored", event.getId());
            return;
        }
        switch (event.getType()) {
            case "checkout.session.completed" -> pageCompleted(event, session(event));
            case "checkout.session.expired" -> pageExpired(event, session(event));
            // Only these two are forwarded ("stripe listen --events ..."), and a webhook endpoint in Stripe's dashboard
            // would subscribe to these two only. Anything else is acknowledged and left alone
            default -> log.info("Stripe event {} ({}) is not one payment handles, ignored", event.getId(),
                    event.getType());
        }
        handledEvents.save(new StripeEvent(event.getId(), event.getType()));
    }

    private void pageCompleted(Event event, CheckoutSessionData session) {
        // The customer finished the page. With a card, the money is there ("paid"). Methods that settle later (bank
        // transfers) say "unpaid" here and send checkout.session.async_payment_succeeded when they do: not used yet
        if (!"paid".equals(session.paymentStatus())) {
            log.info("Page {} completed but {}, the payment keeps waiting", session.id(), session.paymentStatus());
            return;
        }
        paymentFor(session).ifPresent(payment -> {
            payment.succeeded();
            log.info("Payment for order {} succeeded (page {})", payment.getOrderId(), session.id());
            paymentEvents.publish(new PaymentSucceeded(PaymentEvents.eventIdFor(event.getId()), happenedAt(event),
                    payment.getOrderId(), payment.getId(), payment.getAmount(), payment.getCurrency()));
        });
    }

    private void pageExpired(Event event, CheckoutSessionData session) {
        paymentFor(session).ifPresent(payment -> {
            payment.failed();
            log.info("Payment for order {} failed: the page expired unpaid (page {})", payment.getOrderId(),
                    session.id());
            paymentEvents.publish(new PaymentFailed(PaymentEvents.eventIdFor(event.getId()), happenedAt(event),
                    payment.getOrderId(), "expired"));
        });
    }

    // When Stripe created its event, in seconds since 1970: the moment the payment succeeded or the page expired.
    // The same on every repeat of the event
    private static Instant happenedAt(Event event) {
        return Instant.ofEpochSecond(event.getCreated());
    }

    // A page payment never created: a Payment Link from the dashboard, or another program on the same Stripe account.
    // Acknowledged and ignored: an error answer would only make Stripe send it again, for 3 days
    private Optional<Payment> paymentFor(CheckoutSessionData session) {
        Optional<Payment> payment = payments.findByStripeSessionId(session.id());
        if (payment.isEmpty()) {
            log.warn("Stripe event for a page payment does not know ({}, orderId {}), ignored", session.id(),
                    session.metadata() == null ? null : session.metadata().get("orderId"));
        }
        return payment;
    }

    // The event's object, read from its raw JSON into our own record. stripe-java could turn it into a Session itself,
    // but only if the event was written in exactly the API version the library was made for; "stripe listen" sends
    // events in the Stripe account's own version, which may differ. Reading the few fields we need works with any
    private CheckoutSessionData session(Event event) {
        return json.readValue(event.getDataObjectDeserializer().getRawJson(), CheckoutSessionData.class);
    }
}
