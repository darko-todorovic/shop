package com.shop.cart;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// There is no /cart/{customerId}: the cart is always the caller's own. Who the caller is comes from the token,
// which Keycloak signed, so nobody can reach someone else's cart by changing a URL.
// @AuthenticationPrincipal hands us the checked token; its "sub" (subject) claim is the user's id in Keycloak
@RestController
@RequestMapping("/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public CartResponse getCart(@AuthenticationPrincipal Jwt token) {
        return cartService.getCart(token.getSubject());
    }

    // PUT SETS the quantity, it does not add to it: sending the same request twice gives the same cart.
    // Quantity 0 removes the product. Returns the whole cart, so the client can show it without another request.
    // @Valid: check the annotations in CartItemRequest first; if any fails -> 400 with the invalid fields
    @PutMapping("/items/{productId}")
    public CartResponse setQuantity(@AuthenticationPrincipal Jwt token, @PathVariable Long productId,
                                    @Valid @RequestBody CartItemRequest request) {
        return cartService.setQuantity(token.getSubject(), productId, request.quantity());
    }

    // 204 also when the product was not in the cart: either way, it is not in the cart now
    @DeleteMapping("/items/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeItem(@AuthenticationPrincipal Jwt token, @PathVariable Long productId) {
        cartService.removeItem(token.getSubject(), productId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@AuthenticationPrincipal Jwt token) {
        cartService.clear(token.getSubject());
    }
}
