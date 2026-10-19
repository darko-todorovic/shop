package com.shop.cart;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

// cart's own settings, everything under "cart." (config-repo/cart-service.properties), as one object.
// A class with setters on purpose, not a record: on POST /actuator/refresh Spring Cloud puts the new values into
// THIS object (a record's fields are final, so it could not), and every bean holding it sees them at once.
// @Validated + @NotNull: cart does not start when the setting is missing
@ConfigurationProperties(prefix = "cart")
@Validated
public class CartProperties {

    // A cart nobody changes for this long is deleted by Redis. Every change starts the time again
    @NotNull
    private Duration timeToLive;

    public Duration getTimeToLive() {
        return timeToLive;
    }

    public void setTimeToLive(Duration timeToLive) {
        this.timeToLive = timeToLive;
    }
}
