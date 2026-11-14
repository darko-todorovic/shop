package com.shop.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// The gateway: the single entry point for everything that comes from outside (the .http files, later the Angular
// app). It has no business logic and no database: it forwards each request to the service that owns it (GatewayRoutes)
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
