package com.shop.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true) // every public method runs in a read-only transaction; lazy loading works inside it
public class OrderService {

    // Newest first. Orders created in the same microsecond are ordered by id, so the order of a list never changes
    // between requests and no order shows up twice or goes missing when the client moves between pages
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    // The client chooses the page and its size, never the sort: "my orders" is always newest first.
    // Only placed orders: a draft (NEW) has no reserved stock and no payment page yet, so to the customer it is not an
    // order yet; and a draft the clean-up cancelled (step 9.3) never became one: its customer got a 503
    public Page<OrderSummaryResponse> findMyOrders(String customerId, Pageable pageable) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        return orderRepository.findByCustomerIdAndPlacedAtIsNotNull(customerId, newestFirst)
                .map(OrderSummaryResponse::from);
    }

    // The same answer for "does not exist", "belongs to someone else" and "was never placed": the caller learns
    // nothing about other customers' orders, not even that they exist
    public OrderResponse findMyOrder(String customerId, Long id) {
        return orderRepository.findByIdAndCustomerIdAndPlacedAtIsNotNull(id, customerId)
                .map(OrderResponse::from)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }
}
