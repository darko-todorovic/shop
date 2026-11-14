package com.shop.payment.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Switches on Spring's scheduler, for payment's only scheduled job: event/OutboxRelay (step 10.2). Without
// @EnableScheduling, @Scheduled annotations are ignored
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SchedulingConfig {
}
