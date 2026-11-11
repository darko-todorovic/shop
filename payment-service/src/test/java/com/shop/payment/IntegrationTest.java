package com.shop.payment;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// Our own annotation that bundles everything an integration test needs (copied from catalog-service).
// Every test class with exactly this setup shares ONE Spring context, and therefore the same Postgres container:
// Spring caches the context and reuses it for the next test class instead of starting everything again.
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest                             // start the whole application, as in production
@AutoConfigureMockMvc                       // plus MockMvc, to send HTTP requests to it without a real network
@Import(TestcontainersConfiguration.class)  // plus the Postgres container
public @interface IntegrationTest {
}
