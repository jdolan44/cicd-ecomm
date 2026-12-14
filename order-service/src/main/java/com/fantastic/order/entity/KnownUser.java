package com.fantastic.order.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * order-service's own copy of what it needs to know about a user-service user,
 * kept up to date from the user-events topic (UserRegistered,
 * UserDeactivated): the ID, the Keycloak identity (token issuer and subject)
 * and the status. No name or e-mail address.
 *
 * The identity is how a request's token is matched to a user ID. It is null
 * only for a user first seen through UserDeactivated, until UserRegistered
 * brings it.
 */
@Entity
@Table(name = "known_users", uniqueConstraints = @UniqueConstraint(
        name = "uk_known_users_identity", columnNames = {"issuer", "subject"}))
public class KnownUser {

    /** The user-service ID (int64 in user.proto); assigned by user-service, not here. */
    @Id
    private Long userId;

    /** The token's iss claim, e.g. https://keycloak.example/realms/ecommerce. */
    @Column(length = 255)
    private String issuer;

    /** The token's sub claim: the Keycloak user's ID within that issuer. */
    @Column(length = 255)
    private String subject;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private KnownUserStatus status;

    @Column(nullable = false)
    private Instant updatedAt;

    protected KnownUser() {
        // for JPA
    }

    public KnownUser(long userId, String issuer, String subject, KnownUserStatus status) {
        this.userId = userId;
        this.issuer = issuer;
        this.subject = subject;
        this.status = status;
        this.updatedAt = Instant.now();
    }

    /** A user known only by ID so far (a UserDeactivated seen before its UserRegistered). */
    public KnownUser(long userId, KnownUserStatus status) {
        this(userId, null, null, status);
    }

    /** @return false, changing nothing, if the user was already deactivated */
    public boolean deactivate() {
        if (status == KnownUserStatus.DEACTIVATED) {
            return false;
        }
        this.status = KnownUserStatus.DEACTIVATED;
        this.updatedAt = Instant.now();
        return true;
    }

    /**
     * Records the identity of a user known only by ID. The status is left as it is.
     *
     * @return false, changing nothing, if the user already has an identity
     */
    public boolean linkIdentity(String issuer, String subject) {
        if (hasIdentity()) {
            return false;
        }
        this.issuer = issuer;
        this.subject = subject;
        this.updatedAt = Instant.now();
        return true;
    }

    public boolean hasIdentity() {
        return issuer != null && subject != null;
    }

    public Long getUserId() {
        return userId;
    }

    public String getIssuer() {
        return issuer;
    }

    public String getSubject() {
        return subject;
    }

    public KnownUserStatus getStatus() {
        return status;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
