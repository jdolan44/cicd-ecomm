package com.fantastic.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings for the gRPC calls order-service makes to user-service and
 * inventory-service ({@code order.grpc.*}).
 *
 * @param deadline how long each gRPC call may take before it is abandoned and
 *        POST /api/orders answers 503 Service Unavailable
 */
@ConfigurationProperties(prefix = "order.grpc")
public record OrderGrpcProperties(@DefaultValue("2s") Duration deadline) {
}
