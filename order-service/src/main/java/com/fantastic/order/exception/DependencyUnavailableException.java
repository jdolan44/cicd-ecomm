package com.fantastic.order.exception;

import io.grpc.Status;

/**
 * A service order-service depends on did not answer in time, or failed.
 * Answered with 503 Service Unavailable so the client can retry later.
 */
public class DependencyUnavailableException extends RuntimeException {

    private final String dependency;

    public DependencyUnavailableException(String dependency, Status status, Throwable cause) {
        super(describe(dependency, status), cause);
        this.dependency = dependency;
    }

    public String getDependency() {
        return dependency;
    }

    private static String describe(String dependency, Status status) {
        if (status.getCode() == Status.Code.DEADLINE_EXCEEDED) {
            return dependency + " did not answer in time";
        }
        return dependency + " is unavailable (" + status.getCode() + ")";
    }
}
