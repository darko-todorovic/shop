package com.shop.cart.catalog;

import com.shop.cart.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

// catalog has NO running instance at all: it was stopped cleanly and signed out of Eureka. The address stays
// lb://catalog-service, as in production; tests have no Eureka, so Spring Cloud LoadBalancer finds no instance,
// exactly that situation. It throws before any HTTP request is made, and that must count as "catalog is unavailable"
// (503), like a catalog that does not answer.
// The same annotations as ActuatorIntegrationTest, so both share one Spring context
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CatalogNoInstancesIntegrationTest {

    @Autowired
    ProductCatalog productCatalog;

    @Test
    void noRunningCatalogMeansCatalogIsUnavailable() {
        assertThatThrownBy(() -> productCatalog.getProduct(5L)).isInstanceOf(CatalogUnavailableException.class);
    }
}
