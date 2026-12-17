package com.fantastic.order.repository;

import com.fantastic.order.entity.KnownUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface KnownUserRepository extends JpaRepository<KnownUser, Long> {

    Optional<KnownUser> findByIssuerAndSubject(String issuer, String subject);
}
