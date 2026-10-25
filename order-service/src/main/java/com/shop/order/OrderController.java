package com.shop.order;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// "My orders". Like the cart, the orders are always the caller's own: there is no ?customerId=... parameter.
// Who the caller is comes from the token (its "sub" claim), which Keycloak signed and nobody can change.
// Which orders the caller may see is decided by the DATA (whose order is it?), not only by the role:
// the security rules let every customer in, and the queries then return only the caller's own orders
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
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
}
