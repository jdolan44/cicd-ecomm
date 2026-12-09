package com.fantastic.order.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * order-service's own copy of what it needs to know about a user-service user,
 * kept up to date from the user-events topic (UserRegistered,
 * UserDeactivated). Only the ID and status: no name or e-mail address.
 */
@Entity
@Table(name = "known_users")
public class KnownUser {

    /** The user-service ID (int64 in user.proto); assigned by user-service, not here. */
    @Id
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private KnownUserStatus status;

    @Column(nullable = false)
    private Instant updatedAt;

    protected KnownUser() {
        // for JPA
    }

    public KnownUser(long userId, KnownUserStatus status) {
        this.userId = userId;
        this.status = status;
        this.updatedAt = Instant.now();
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

    public Long getUserId() {
        return userId;
    }

    public KnownUserStatus getStatus() {
        return status;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
