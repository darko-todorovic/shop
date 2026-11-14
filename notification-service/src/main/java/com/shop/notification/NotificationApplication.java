package com.shop.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// notification-service: reads OrderPaid events from Kafka and emails the customer a confirmation.
// A service without a database: it keeps nothing, everything it needs comes inside the event
@SpringBootApplication
public class NotificationApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationApplication.class, args);
    }
}
