package com.fantastic.inventory;

import com.fantastic.inventory.grpc.ProductServiceGrpc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.GrpcSecurity;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration(proxyBeanMethods = false)
class InventorySecurityConfiguration {
    private static final String PRODUCTS = "/api/v1/products/**";
    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    @Bean
    SecurityFilterChain inventoryHttpSecurity(HttpSecurity http, JwtAuthenticationConverter roles) throws Exception {
        return http
                .cors(withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, PRODUCTS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PRODUCTS).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, PRODUCTS).permitAll()
                        .requestMatchers(PRODUCTS).hasAuthority(ADMIN_AUTHORITY)
                        .anyRequest().permitAll())
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.jwtAuthenticationConverter(roles)))
                .build();
    }

    @Bean
    @GlobalServerInterceptor
    AuthenticationProcessInterceptor inventoryGrpcSecurity(GrpcSecurity grpc, JwtAuthenticationConverter roles)
            throws Exception {
        return grpc
                .authorizeRequests(requests -> requests
                        .methods(ProductServiceGrpc.getUpdateProductMethod().getFullMethodName())
                        .hasAuthority(ADMIN_AUTHORITY)
                        .allRequests().permitAll())
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.jwtAuthenticationConverter(roles)))
                .build();
    }

    @Bean
    JwtAuthenticationConverter inventoryRoles() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt ->
                jwt.getClaim("realm_access") instanceof Map<?, ?> realmAccess
                        && realmAccess.get("roles") instanceof Collection<?> roles
                        && roles.contains("admin")
                        ? List.of(new SimpleGrantedAuthority(ADMIN_AUTHORITY))
                        : List.of());
        return converter;
    }
}
