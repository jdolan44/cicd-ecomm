package com.fantastic.user.repository;

import com.fantastic.user.entity.User;
import com.fantastic.user.entity.UserStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>
{
    Optional<User> findByIdentityIssuerAndIdentitySubject(String issuer, String subject);

    boolean existsByIdentityIssuerAndIdentitySubject(String issuer, String subject);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    long countByStatus(UserStatus status);
}
