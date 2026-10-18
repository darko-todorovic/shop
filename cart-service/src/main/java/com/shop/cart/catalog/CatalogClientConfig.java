package com.shop.cart.catalog;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

// Registers CatalogClient as a bean, in the HTTP service group "catalog". Behind the scenes Spring Boot builds a
// RestClient for the group (with its base URL from spring.http.serviceclient.catalog.*, and Spring Boot's JSON
// settings), and an HttpServiceProxyFactory turns the interface into an object that sends the requests
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "catalog", types = CatalogClient.class)
class CatalogClientConfig {
}
