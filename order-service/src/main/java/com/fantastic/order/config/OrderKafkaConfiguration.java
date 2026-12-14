package com.fantastic.order.config;

import com.fantastic.order.exception.MalformedEventException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Kafka consumers' error handling, and scheduling for OrderEventRelay.
 *
 * <p>Kept out of OrderApplication so that slice tests such as @WebMvcTest,
 * which skip scanned @Configuration classes, start without Kafka or a relay.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class OrderKafkaConfiguration {

    /**
     * A failing event is retried three times, a second apart (the database
     * may be briefly unavailable, or an optimistic lock lost), then logged and
     * skipped. An event that cannot be parsed is skipped at once: retrying
     * would not change it. A dead-letter topic can later replace "skipped".
     */
    @Bean
    DefaultErrorHandler orderEventErrorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(new FixedBackOff(1000L, 3L));
        handler.addNotRetryableExceptions(MalformedEventException.class);
        return handler;
    }
}
