package com.fantastic.order.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Local copy of the users this service has heard of (registered, or has placed
 * an order). Holds only the ID and whether the user is active: no e-mail
 * address or name. Not used yet.
 */
@Entity
@Table(name = "known_users")
public class KnownUser {

    /** The user-service ID; not generated here. */
    @Id
    private UUID userId;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false)
    private Instant updatedAt;

    protected KnownUser() {
        // for JPA
    }

    public KnownUser(UUID userId) {
        this.userId = userId;
        this.active = true;
        this.updatedAt = Instant.now();
    }

    public void deactivate() {
        this.active = false;
        this.updatedAt = Instant.now();
    }

    public UUID getUserId() {
        return userId;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
