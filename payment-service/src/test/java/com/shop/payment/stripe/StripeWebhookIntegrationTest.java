package com.shop.payment.stripe;

import com.shop.payment.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

// POST /webhooks/stripe with webhooks signed the way Stripe signs them: the test computes the signature itself
// (sign() below), so it also shows exactly how the check works. No token anywhere: Stripe has none.
// The webhook secret is set here, so a real STRIPE_WEBHOOK_SECRET on this machine cannot get in the way
@SpringBootTest(properties = "stripe.webhook-secret=" + StripeWebhookIntegrationTest.WEBHOOK_SECRET)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class StripeWebhookIntegrationTest {

    static final String WEBHOOK_SECRET = "whsec_test-secret";

    // A checkout.session.completed event as Stripe sends it, cut down to the fields that matter here
    private static final String PAGE_PAID = """
            {"id": "evt_test_1", "object": "event", "type": "checkout.session.completed",
             "data": {"object": {"id": "cs_test_a1", "object": "checkout.session", "payment_status": "paid",
                                 "metadata": {"orderId": "41"}}}}
            """;

    @Autowired
    MockMvcTester mvc;

    @Test
    void aWebhookSignedWithOurSecretIsAccepted(CapturedOutput log) {
        assertThat(deliver(PAGE_PAID, sign(PAGE_PAID, WEBHOOK_SECRET, Instant.now())))
                .hasStatusOk();

        assertThat(log).contains("Stripe event evt_test_1 (checkout.session.completed)");
    }

    // Someone who knows our address but not the secret: "order 41 is paid", without paying
    @Test
    void aWebhookSignedWithAnotherSecretIsRejected(CapturedOutput log) {
        assertThat(deliver(PAGE_PAID, sign(PAGE_PAID, "whsec_guessed", Instant.now())))
                .hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(log).contains("Rejected a webhook").doesNotContain("Stripe event evt_test_1");
    }

    // A real Stripe signature, but the body was changed on the way: the signature no longer matches
    @Test
    void aChangedWebhookIsRejected() {
        String signature = sign(PAGE_PAID, WEBHOOK_SECRET, Instant.now());
        String changed = PAGE_PAID.replace("\"orderId\": \"41\"", "\"orderId\": \"42\"");

        assertThat(deliver(changed, signature)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // A real, unchanged webhook from 10 minutes ago, recorded and sent again: older than the 5 minutes allowed
    @Test
    void anOldWebhookIsRejected() {
        String tenMinutesAgo = sign(PAGE_PAID, WEBHOOK_SECRET, Instant.now().minusSeconds(600));

        assertThat(deliver(PAGE_PAID, tenMinutesAgo)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aWebhookWithoutSignatureIsRejected() {
        assertThat(mvc.post().uri("/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(PAGE_PAID))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult deliver(String payload, String signature) {
        return mvc.post().uri("/webhooks/stripe").contentType(MediaType.APPLICATION_JSON)
                .header("Stripe-Signature", signature).content(payload).exchange();
    }

    // What Stripe does before sending a webhook: HMAC-SHA256 with the webhook secret as the key (the whole string,
    // "whsec_" included), over "<timestamp>.<body>". The header carries the timestamp and the result in hex
    private static String sign(String payload, String secret, Instant timestamp) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signature = hmac.doFinal(
                    (timestamp.getEpochSecond() + "." + payload).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestamp.getEpochSecond() + ",v1=" + HexFormat.of().formatHex(signature);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
