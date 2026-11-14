package com.shop.order;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

// "My orders" and checkout. Like the cart, the orders are always the caller's own: there is no ?customerId=...
// parameter. Who the caller is comes from the token (its "sub" claim), which Keycloak signed and nobody can change.
// Which orders the caller may see is decided by the DATA (whose order is it?), not only by the role:
// the security rules let every customer in, and the queries then return only the caller's own orders
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;
    private final CheckoutService checkoutService;

    public OrderController(OrderService orderService, CheckoutService checkoutService) {
        this.orderService = orderService;
        this.checkoutService = checkoutService;
    }

    // Example: GET /orders?page=0&size=20. A sort parameter is ignored: always newest first
    @GetMapping
    public PagedModel<OrderSummaryResponse> findMyOrders(@AuthenticationPrincipal Jwt token,
                                                         @PageableDefault(size = 20) Pageable pageable) {
        // PagedModel: Spring Data's stable JSON shape for a page: {"content": [...], "page": {...}}
        return new PagedModel<>(orderService.findMyOrders(token.getSubject(), pageable));
    }

    // 404 for another customer's order, not 403: a 403 would confirm that the order exists
    @GetMapping("/{id}")
    public OrderResponse findMyOrder(@AuthenticationPrincipal Jwt token, @PathVariable Long id) {
        return orderService.findMyOrder(token.getSubject(), id);
    }

    // Checkout: places an order from the caller's cart. No request body: the cart IS the input.
    // 201 Created, the Location header points to the new order, and the body is the order (PENDING_PAYMENT).
    // Errors (GlobalExceptionHandler): empty cart or not enough stock -> 409, cart or catalog unavailable -> 503
    @PostMapping
    public ResponseEntity<OrderResponse> checkout(@AuthenticationPrincipal Jwt token,
                                                  // The client's key for this checkout attempt, the same on every
                                                  // retry of it. Required: missing, or not a UUID -> 400
                                                  @RequestHeader("Idempotency-Key") UUID idempotencyKey) {
        // The customer's email address comes from the token too (Keycloak adds it with the "email" scope)
        OrderResponse order = checkoutService.checkout(token.getSubject(), token.getClaimAsString("email"),
                idempotencyKey);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(order.id())
                .toUri();
        return ResponseEntity.created(location).body(order);
    }
}
