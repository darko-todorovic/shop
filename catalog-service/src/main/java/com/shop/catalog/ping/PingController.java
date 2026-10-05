package com.shop.catalog.ping;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// Temporary endpoint to prove the service runs. We remove it in step 1.4, when real endpoints exist.
@RestController
public class PingController {

    @GetMapping("/ping")
    public String ping() {
        return "pong from catalog-service";
    }
}
