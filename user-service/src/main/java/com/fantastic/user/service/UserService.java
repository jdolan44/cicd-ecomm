package com.fantastic.user.service;

import com.fantastic.user.entity.OutboxEvent;
import com.fantastic.user.entity.User;
import com.fantastic.user.entity.UserStatus;
import com.fantastic.user.exception.UserAlreadyExistsException;
import com.fantastic.user.exception.UserNotFoundException;
import com.fantastic.user.exception.UserValidationException;
import com.fantastic.user.messaging.UserEventFactory;
import com.fantastic.user.repository.OutboxEventRepository;
import com.fantastic.user.repository.UserRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class UserService
{
    private final UserRepository userRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final UserEventFactory userEventFactory;
    private final Counter registeredUsers;
    private final Counter deactivatedUsers;

    public UserService(UserRepository userRepository,
                       OutboxEventRepository outboxEventRepository,
                       UserEventFactory userEventFactory,
                       MeterRegistry meterRegistry)
    {
        this.userRepository = userRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.userEventFactory = userEventFactory;

        this.registeredUsers = Counter.builder("users.registered")
                .description("Users successfully registered")
                .register(meterRegistry);

        this.deactivatedUsers = Counter.builder("users.deactivated")
                .description("Users deactivated from the active state")
                .register(meterRegistry);

        Gauge.builder("users.active",
                        userRepository,
                        repository -> repository.countByStatus(UserStatus.ACTIVE))
                .description("Current number of active users")
                .register(meterRegistry);
    }

    @Transactional
    public User registerUser(String username,
                             String email,
                             String displayName,
                             String identityIssuer,
                             String identitySubject)
    {
        validateUser(username, email, displayName);

        if (userRepository.existsByIdentityIssuerAndIdentitySubject(identityIssuer, identitySubject))
        {
            throw new UserAlreadyExistsException("This identity already has a user profile");
        }

        if (userRepository.existsByUsername(username))
        {
            throw new UserAlreadyExistsException("Username is already in use");
        }

        if (userRepository.existsByEmail(email))
        {
            throw new UserAlreadyExistsException("Email is already in use");
        }

        User newUser = new User(username, email, displayName, identityIssuer, identitySubject);
        User savedUser = userRepository.save(newUser);
        OutboxEvent userRegisteredOutboxEvent = userEventFactory.createUserRegisteredOutboxEvent(savedUser);
        outboxEventRepository.save(userRegisteredOutboxEvent);
        registeredUsers.increment();
        return savedUser;
    }

    @Transactional(readOnly = true)
    public User getUserByIdentity(String issuer, String subject)
    {
        return userRepository.findByIdentityIssuerAndIdentitySubject(issuer, subject)
            .orElseThrow(UserNotFoundException::new);
    }

    public User getUserById(Long id)
    {
        Optional<User> user = userRepository.findById(id);

        if (user.isEmpty())
        {
            throw new UserNotFoundException(id);
        }

        return user.get();
    }

    @Transactional
    public User deactivateUser(Long id)
    {
        User user = getUserById(id);
        boolean wasActive = user.getStatus() == UserStatus.ACTIVE;
        user.deactivate();
        User savedUser = userRepository.save(user);

        if (wasActive)
        {
            OutboxEvent userDeactivatedOutboxEvent = userEventFactory.createUserDeactivatedOutboxEvent(savedUser);
            outboxEventRepository.save(userDeactivatedOutboxEvent);
            deactivatedUsers.increment();
        }

        return savedUser;
    }

    private void validateUser(String username, String email, String displayName)
    {
        if (username == null || username.isBlank() || username.length() > 50)
        {
            throw new UserValidationException(
                    "Username is required and cannot exceed 50 characters");
        }

        if (email == null || email.isBlank() || email.length() > 255)
        {
            throw new UserValidationException(
                    "Email is required and cannot exceed 255 characters");
        }

        if (displayName != null && displayName.length() > 100)
        {
            throw new UserValidationException(
                    "Display name cannot exceed 100 characters");
        }
    }
}
