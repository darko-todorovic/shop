package com.shop.order.cart;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

// Registers CartClient as a bean, in the HTTP service group "cart". Spring Boot builds the group's RestClient with
// the base URL and timeouts from spring.http.serviceclient.cart.*
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "cart", types = CartClient.class)
class CartClientConfig {

    // Spring Boot hands every group's RestClient.Builder to all beans of this type before building the client.
    // This one adds the token relay to the "cart" group only: other groups (catalog, in step 6.5) must not send the
    // customer's token, they will send order-service's own
    @Bean
    RestClientHttpServiceGroupConfigurer cartTokenRelay() {
        return groups -> groups.filterByName("cart")
                .forEachClient((group, builder) -> builder.requestInterceptor(new BearerTokenRelay()));
    }
}
