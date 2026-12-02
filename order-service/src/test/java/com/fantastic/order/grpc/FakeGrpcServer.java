package com.fantastic.order.grpc;

import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.InsecureServerCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeUnit;

/**
 * A gRPC server hosting a fake user-service and a fake inventory-service, and
 * a channel to it.
 *
 * <p>{@code new FakeGrpcServer()} runs in-process and opens no network port.
 * {@link #onLocalPort()} listens on a free localhost port instead, for Spring
 * channels configured with a {@code static://localhost:<port>} target (Spring
 * gRPC does not route a named channel to an in-process target).
 */
public final class FakeGrpcServer implements AutoCloseable {

    public final FakeUserService users = new FakeUserService();
    public final FakeProductService products = new FakeProductService();

    private final Server server;
    private final ManagedChannel channel;

    /** An in-process server with a generated, unique name. */
    public FakeGrpcServer() {
        String name = InProcessServerBuilder.generateName();
        this.server = start(InProcessServerBuilder.forName(name)
                .addService(users)
                .addService(products)
                .build());
        this.channel = InProcessChannelBuilder.forName(name).build();
    }

    private FakeGrpcServer(int port) {
        this.server = start(Grpc.newServerBuilderForPort(port, InsecureServerCredentials.create())
                .addService(users)
                .addService(products)
                .build());
        this.channel = Grpc.newChannelBuilderForAddress(
                "localhost", server.getPort(), InsecureChannelCredentials.create()).build();
    }

    /** A plaintext server on a free port of this machine; see {@link #target()}. */
    public static FakeGrpcServer onLocalPort() {
        return new FakeGrpcServer(0);
    }

    private static Server start(Server server) {
        try {
            return server.start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The address Spring gRPC channel properties need, e.g. static://localhost:51234. */
    public String target() {
        return "static://localhost:" + server.getPort();
    }

    public ManagedChannel channel() {
        return channel;
    }

    /** Stops the server but keeps the channel, so calls find nothing listening. */
    public void stopServer() throws InterruptedException {
        server.shutdownNow();
        server.awaitTermination(5, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        channel.shutdownNow();
        server.shutdownNow();
    }
}
