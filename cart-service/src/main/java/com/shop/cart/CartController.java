package com.shop.cart;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/cart")
public class CartController {

    // There is no /cart/{customerId}: the cart is always the caller's own. Who the caller is comes from the
    // token, which Keycloak signed, so nobody can ask for someone else's cart by changing a URL.
    // @AuthenticationPrincipal hands us the checked token; its "sub" (subject) claim is the user's id in Keycloak.
    // For now every cart is empty: step 4.2 stores carts in Redis
    @GetMapping
    public CartResponse getCart(@AuthenticationPrincipal Jwt token) {
        return new CartResponse(token.getSubject(), List.of());
    }
}
