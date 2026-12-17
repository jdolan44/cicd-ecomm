package com.fantastic.order.config;

import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.ImportGrpcClients;

/**
 * Blocking stubs for the services order-service asks before it accepts an
 * order. Each target is a channel name; its address is set in
 * application.properties (spring.grpc.client.channel.users / .inventory).
 *
 * <p>Kept out of OrderApplication so that slice tests such as @WebMvcTest,
 * which skip scanned @Configuration classes, start without gRPC.
 */
@Configuration(proxyBeanMethods = false)
@ImportGrpcClients(target = "users", types = UserServiceGrpc.UserServiceBlockingStub.class)
@ImportGrpcClients(target = "inventory", types = ProductServiceGrpc.ProductServiceBlockingStub.class)
public class OrderGrpcConfiguration {
}
