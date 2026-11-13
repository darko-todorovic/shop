package com.shop.order.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Switches on Spring's scheduler: every @Scheduled method (saga/DraftCleanup) runs on its own timer, on a thread of
// Spring Boot's task scheduler. Without @EnableScheduling the annotations are ignored.
// On by default; the tests switch it off (order.scheduling.enabled=false) and call the job themselves
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "order.scheduling.enabled", matchIfMissing = true)
public class SchedulingConfig {
}
