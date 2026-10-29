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
    // Drafts (NEW) are left out: their stock is not reserved, so to the customer they are not orders yet
    public Page<OrderSummaryResponse> findMyOrders(String customerId, Pageable pageable) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        return orderRepository.findByCustomerIdAndStatusNot(customerId, OrderStatus.NEW, newestFirst)
                .map(OrderSummaryResponse::from);
    }

    // The same answer for "does not exist", "belongs to someone else" and "is a draft": the caller learns nothing
    // about other customers' orders, not even that they exist
    public OrderResponse findMyOrder(String customerId, Long id) {
        return orderRepository.findByIdAndCustomerIdAndStatusNot(id, customerId, OrderStatus.NEW)
                .map(OrderResponse::from)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }
}
