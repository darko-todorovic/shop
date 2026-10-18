package com.shop.cart.config;

import com.shop.cart.CartController;
import com.shop.cart.CartResponse;
import com.shop.cart.CartService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.util.List;

import static com.shop.cart.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Tests the rules in SecurityConfig: only customers may use a cart, and only their own.
// The service is a mock: here we only care whether a request gets THROUGH security, and for whom
@WebMvcTest(CartController.class)
@Import(SecurityConfig.class)
class SecurityRulesTest {

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    CartService cartService;

    @Test
    void withoutATokenTheCartIsUnauthorized() {
        assertThat(mvc.get().uri("/cart"))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .headers().containsHeader("WWW-Authenticate");

        verifyNoInteractions(cartService);
    }

    @Test
    void anAdminIsNotACustomer() {
        assertThat(mvc.get().uri("/cart").with(user("bob-id", "admin")))
                .hasStatus(HttpStatus.FORBIDDEN);

        verifyNoInteractions(cartService);
    }

    // The controller asks for the cart of the user in the token: "alice-id" here, never an id from the URL
    @Test
    void aCustomerGetsTheirOwnCart() {
        when(cartService.getCart("alice-id")).thenReturn(new CartResponse("alice-id", List.of(), BigDecimal.ZERO));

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
