package com.shop.order.payment;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

// Registers PaymentClient as a bean, in the HTTP service group "payment" (base URL and timeouts from
// spring.http.serviceclient.payment.*). Every request of that group carries order-service's own token
// (config/ServiceTokenConfig), like catalog's
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "payment", types = PaymentClient.class)
class PaymentClientConfig {
}
