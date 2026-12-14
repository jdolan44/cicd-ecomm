package com.fantastic.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

@Entity
@Table(name = "users", uniqueConstraints = @UniqueConstraint(
        name = "uk_users_identity", columnNames = {"identity_issuer", "identity_subject"}))
public class User
{

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "identity_issuer", nullable = false, updatable = false)
    private String identityIssuer;

    @Column(name = "identity_subject", nullable = false, updatable = false)
    private String identitySubject;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(length = 100)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status = UserStatus.ACTIVE;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant deactivatedAt;

    protected User()
    {
    }

    public User(String username, String email, String displayName, String identityIssuer, String identitySubject)
    {
        this.username = username;
        this.email = email;
        this.displayName = displayName;
        this.identityIssuer = identityIssuer;
        this.identitySubject = identitySubject;
    }

    @PrePersist
    protected void onCreate()
    {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate()
    {
        updatedAt = Instant.now();
    }

    public void deactivate()
    {
        status = UserStatus.DEACTIVATED;
        deactivatedAt = Instant.now();
    }

    public void reactivate()
    {
        status = UserStatus.ACTIVE;
        deactivatedAt = null;
    }

    public Long getId()
    {
        return id;
    }

    public String getIdentityIssuer()
    {
        return identityIssuer;
    }

    public String getIdentitySubject()
    {
        return identitySubject;
    }

    public String getUsername()
    {
        return username;
    }

    public void setUsername(String username)
    {
        this.username = username;
    }

    public String getEmail()
    {
        return email;
    }

    public void setEmail(String email)
    {
        this.email = email;
    }

    public String getDisplayName()
    {
        return displayName;
    }

    public void setDisplayName(String displayName)
    {
        this.displayName = displayName;
    }

    public UserStatus getStatus()
    {
        return status;
    }

    public Instant getCreatedAt()
    {
        return createdAt;
    }

    public Instant getUpdatedAt()
    {
        return updatedAt;
    }

    public Instant getDeactivatedAt()
    {
        return deactivatedAt;
    }
}
