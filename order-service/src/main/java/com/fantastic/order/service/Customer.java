package com.fantastic.order.service;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;

import java.util.Objects;

/**
 * Who is calling: the token's issuer and subject, exactly as Keycloak wrote
 * them. OrderService maps them to a user-service ID through known_users.
 */
public record Customer(String issuer, String subject) {

    public Customer {
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(subject, "subject");
    }

    public static Customer of(Jwt jwt) {
        // The raw iss string, not jwt.getIssuer(): it must match what user-service sent, character for character.
        return new Customer(jwt.getClaimAsString(JwtClaimNames.ISS), jwt.getSubject());
    }
}
