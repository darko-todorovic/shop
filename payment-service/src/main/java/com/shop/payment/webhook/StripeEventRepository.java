package com.shop.payment.webhook;

import org.springframework.data.jpa.repository.JpaRepository;

interface StripeEventRepository extends JpaRepository<StripeEvent, String> {
}
