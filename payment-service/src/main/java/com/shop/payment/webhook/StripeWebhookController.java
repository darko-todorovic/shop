package com.shop.payment.webhook;

import com.shop.payment.stripe.StripeProperties;
import com.stripe.StripeClient;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

// Where Stripe tells payment what happened to its payment pages: an HTTP POST from Stripe's servers (locally: from
// "stripe listen", which forwards them). This is the only proof that a page was paid. Open without a token
// (SecurityConfig): every request must instead carry Stripe's signature, checked here before anything else
@RestController
public class StripeWebhookController {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

    private final StripeClient stripe;
    private final String webhookSecret;
    private final StripeEventHandler handler;

    public StripeWebhookController(StripeClient stripe, StripeProperties properties, StripeEventHandler handler) {
        this.stripe = stripe;
        this.webhookSecret = properties.webhookSecret();
        this.handler = handler;
    }

    // The body as a String, exactly as it arrived: the signature is computed over these very bytes. Letting Jackson
    // read it into objects and write it back would change spaces or field order, and no signature would ever match.
    // The header looks like  Stripe-Signature: t=1731150000,v1=5257a869e7ec...  (t: when Stripe signed it)
    @PostMapping("/webhooks/stripe")
    public ResponseEntity<Void> receive(@RequestBody String payload,
                                        @RequestHeader("Stripe-Signature") String signature) {
        Event event;
        try {
            // stripe-java computes HMAC-SHA256(webhookSecret, t + "." + payload) itself and compares it with v1.
            // It also refuses a t older than 5 minutes, so a recorded webhook cannot be sent again later
            event = stripe.constructEvent(payload, signature, webhookSecret);
        } catch (SignatureVerificationException e) {
            // Not from Stripe (forged, or signed with another secret), changed on the way, or too old: 400, and
            // nothing is done. A missing header never gets here: Spring answers 400 for it already
            log.warn("Rejected a webhook: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }

        // The payload is not logged: it contains the customer's email address
        log.info("Stripe event {} ({})", event.getId(), event.getType());
        // If handling fails (a bug, the database is down), the exception becomes a 500, and Stripe tries again later
        handler.handle(event);
        // Any 2xx tells Stripe "received". Anything else, or no answer within a few seconds, and Stripe sends the
        // same event again, for up to 3 days
        return ResponseEntity.ok().build();
    }
}
