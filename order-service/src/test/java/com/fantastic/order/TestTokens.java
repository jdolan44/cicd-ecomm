package com.fantastic.order;

import com.fantastic.order.config.SecurityConfig;
import com.fantastic.order.service.Customer;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * Keycloak-shaped access tokens for MockMvc, without a Keycloak: the roles go
 * in realm_access.roles and through SecurityConfig's real role mapping.
 */
public final class TestTokens {

    public static final String ISSUER = "http://localhost:8180/realms/ecommerce";
    public static final String ALICE = "6a1f2c1e-0000-4000-8000-00000000a11c";
    public static final String BOB = "6a1f2c1e-0000-4000-8000-000000000b0b";

    private TestTokens() {
    }

    /** A token for the subject with the customer role. */
    public static JwtRequestPostProcessor customer(String subject) {
        return withRoles(subject, SecurityConfig.CUSTOMER_ROLE);
    }

    public static JwtRequestPostProcessor withRoles(String subject, String... roles) {
        return jwt()
                .jwt(token -> token.issuer(ISSUER).subject(subject)
                        .claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(SecurityConfig::realmRoles);
    }

    /** The Jwt itself, for calling the controller directly. */
    public static Jwt jwtFor(String subject) {
        return Jwt.withTokenValue("token").header("alg", "none").issuer(ISSUER).subject(subject).build();
    }

    public static Customer customerOf(String subject) {
        return new Customer(ISSUER, subject);
    }
}
