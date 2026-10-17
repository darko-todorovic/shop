package com.shop.cart.config;

import com.shop.cart.CartController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static com.shop.cart.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;

// Tests the rules in SecurityConfig: only customers may use a cart, and only their own
@WebMvcTest(CartController.class)
@Import(SecurityConfig.class)
class SecurityRulesTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void withoutATokenTheCartIsUnauthorized() {
        assertThat(mvc.get().uri("/cart"))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .headers().containsHeader("WWW-Authenticate");
    }

    @Test
    void anAdminIsNotACustomer() {
        assertThat(mvc.get().uri("/cart").with(user("bob-id", "admin")))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void aCustomerGetsTheirOwnCart() {
        assertThat(mvc.get().uri("/cart").with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"customerId": "alice-id", "items": []}
                        """);
    }

    // Deny by default: a URL nobody planned for still needs a login
    @Test
    void unknownUrlsNeedATokenToo() {
        assertThat(mvc.get().uri("/admin/everything"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }
}
