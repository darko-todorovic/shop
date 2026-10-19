package com.shop.eureka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

// @EnableEurekaServer turns this application into the registry: every service instance registers here at startup
// ("catalog-service is running at 192.168.0.79:8081"), confirms every few seconds that it is still alive
// (a heartbeat), and asks here where the other services run. Dashboard: http://localhost:8761
@SpringBootApplication
@EnableEurekaServer
public class EurekaServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(EurekaServerApplication.class, args);
    }
}
