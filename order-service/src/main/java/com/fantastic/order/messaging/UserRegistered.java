package com.fantastic.order.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * contracts/events/UserRegistered.json, consumed from user-events. Only the
 * fields order-service reads; unknown fields are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserRegistered(UUID eventId, Integer eventVersion, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "UserRegistered";

    @Override
    public String eventType() {
        return TYPE;
    }

    /**
     * @param issuer  the Keycloak token's iss claim for this user
     * @param subject the Keycloak token's sub claim for this user
     * @param status  ACTIVE today; may be absent
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(Long userId, String issuer, String subject, String status) {
        public Payload {
            if (userId == null) {
                throw new IllegalArgumentException(TYPE + " has no userId");
            }
            // Without them the user could never be matched to a token.
            if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
                throw new IllegalArgumentException(TYPE + " has no issuer or subject");
            }
        }
    }
}
