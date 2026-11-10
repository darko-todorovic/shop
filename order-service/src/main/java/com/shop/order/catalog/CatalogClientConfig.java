package com.shop.order.catalog;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

// Registers CatalogClient as a bean, in the HTTP service group "catalog" (base URL and timeouts from
// spring.http.serviceclient.catalog.*). Every request of that group carries order-service's own token
// (config/ServiceTokenConfig)
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "catalog", types = CatalogClient.class)
class CatalogClientConfig {
}
