package com.shop.cart;

import com.shop.cart.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;

import static com.shop.cart.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// The web layer only: request validation and error responses. CartService is a mock, so no Redis is needed
@WebMvcTest(CartController.class)
@Import(SecurityConfig.class)
class CartControllerTest {

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    CartService cartService;

    @Test
    void quantityAbove99IsRejected() {
        assertThat(putQuantity("""
                {"quantity": 100}
                """))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().isLenientlyEqualTo("""
                        {"detail": "The request contains invalid fields",
                         "errors": [{"field": "quantity", "message": "must be less than or equal to 99"}]}
                        """);

        verifyNoInteractions(cartService);
    }

    @Test
    void negativeQuantityIsRejected() {
        assertThat(putQuantity("""
                {"quantity": -1}
                """))
                .hasStatus(HttpStatus.BAD_REQUEST);

        verifyNoInteractions(cartService);
    }

    // Integer, not int, in CartItemRequest: without @NotNull a missing quantity would arrive as 0 and remove the product
    @Test
    void missingQuantityIsRejected() {
        assertThat(putQuantity("{}"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].message").isEqualTo("must not be null");

        verifyNoInteractions(cartService);
    }

    // 0 is valid: it reaches the service, which removes the product
    @Test
    void quantityZeroIsPassedToTheService() {
        when(cartService.setQuantity("alice-id", 1L, 0))
                .thenReturn(new CartResponse("alice-id", List.of(), BigDecimal.ZERO));

        assertThat(putQuantity("""
                {"quantity": 0}
                """))
                .hasStatusOk();

        verify(cartService).setQuantity("alice-id", 1L, 0);
    }

    @Test
    void redisDownIsA503() {
        when(cartService.getCart("alice-id")).thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThat(mvc.get().uri("/cart").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson().extractingPath("$.detail").isEqualTo("The cart is temporarily unavailable, please try again later");
    }

    private MockMvcTester.MockMvcRequestBuilder putQuantity(String body) {
        return mvc.put().uri("/cart/items/1")
                .with(user("alice-id", "customer"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
