package com.shop.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.config.server.EnableConfigServer;

// @EnableConfigServer turns this application into an HTTP server for settings.
// A service asks for its settings with  GET /{application}/{profile}, e.g.  GET /catalog-service/default
// and gets the matching files from config-repo/ as JSON
@SpringBootApplication
@EnableConfigServer
public class ConfigServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConfigServerApplication.class, args);
    }
}
