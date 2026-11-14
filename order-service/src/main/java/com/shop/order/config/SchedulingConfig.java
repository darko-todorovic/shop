package com.shop.order.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Switches on Spring's scheduler: every @Scheduled method runs on its own timer, on a thread of Spring Boot's task
// scheduler (two threads: spring.task.scheduling.pool.size). Without @EnableScheduling the annotations are ignored.
// The jobs: event/OutboxRelay (also in tests: it carries the events to Kafka) and saga/DraftCleanupSchedule (switched
// off in tests)
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SchedulingConfig {
}
