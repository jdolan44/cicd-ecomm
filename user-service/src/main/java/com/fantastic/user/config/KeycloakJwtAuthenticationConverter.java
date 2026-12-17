package com.fantastic.user.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@Component
public class KeycloakJwtAuthenticationConverter implements Converter<Jwt, Collection<GrantedAuthority>>
{
    private static final Map<String, GrantedAuthority> APPLICATION_ROLES = Map.of(
            "user", new SimpleGrantedAuthority("ROLE_USER"),
            "admin", new SimpleGrantedAuthority("ROLE_ADMIN"));

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt)
    {
        if (!(jwt.getClaim("realm_access") instanceof Map<?, ?> realmAccess)
                || !(realmAccess.get("roles") instanceof Collection<?> roles))
        {
            return List.of();
        }

        return APPLICATION_ROLES.entrySet().stream()
                .filter(entry -> roles.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .toList();
    }
}
