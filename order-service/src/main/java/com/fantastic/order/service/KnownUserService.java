package com.fantastic.order.service;

import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.messaging.UserDeactivated;
import com.fantastic.order.messaging.UserRegistered;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Keeps known_users up to date from user-events (read by OrderUserConsumer),
 * and matches a request's {@link Customer} (token issuer and subject) to a
 * user through it (requireActiveCustomer, userIdOf). When an order is placed
 * by a login known_users does not have yet, user-service is asked over gRPC.
 * Idempotent in the same way as OrderService's inventory outcomes: the eventId
 * is recorded in the same transaction as the change. Besides, a UserRegistered
 * never reactivates a user that a UserDeactivated has already deactivated.
 */
@Service
public class KnownUserService {

    private static final Logger log = LoggerFactory.getLogger(KnownUserService.class);

    private final KnownUserRepository users;
    private final ProcessedEventRepository processedEvents;
    private final UserClient userService;

    public KnownUserService(KnownUserRepository users, ProcessedEventRepository processedEvents,
                            UserClient userService) {
        this.users = users;
        this.processedEvents = processedEvents;
        this.userService = userService;
    }

    /**
     * The check before an order is placed: the customer's token identity must
     * belong to a user, and that user must be ACTIVE.
     * known_users, this service's local copy of user-service's users, is asked
     * first. A login it does not know (e.g. its UserRegistered has not arrived
     * yet) is looked up in user-service over gRPC, and the answer is stored in
     * known_users so the next order needs no call.
     *
     * Not @Transactional: no database connection is held while waiting for
     * user-service; each repository call has its own transaction.
     *
     * @return the customer's user ID
     * @throws OrderRejectedException USER_NOT_FOUND or USER_DEACTIVATED
     * @throws DependencyUnavailableException if the login is not in known_users
     *         and user-service cannot be asked
     */
    public long requireActiveCustomer(Customer customer) {
        KnownUser user = find(customer).orElseGet(() -> lookUpInUserService(customer));
        if (user.getStatus() != KnownUserStatus.ACTIVE) {
            throw OrderRejectedException.userDeactivated(user.getUserId());
        }
        return user.getUserId();
    }

    private KnownUser lookUpInUserService(Customer customer) {
        UserClient.RemoteUser remote = userService.findByIdentity(customer.issuer(), customer.subject())
                .orElseThrow(OrderRejectedException::customerNotRegistered);
        log.info("Login not in known_users; user-service has it as user {} ({})",
                remote.userId(), remote.active() ? "active" : "not active");
        return remember(customer, remote);
    }

    /**
     * Stores what user-service said, as a UserRegistered would. A user known
     * already by ID (e.g. through an earlier UserDeactivated) gets the
     * identity filled in and keeps their status, so a deactivation seen here is
     * never undone. If a UserRegistered or a concurrent order stores the user
     * first, that row is used.
     */
    private KnownUser remember(Customer customer, UserClient.RemoteUser remote) {
        try {
            Optional<KnownUser> known = users.findById(remote.userId());
            if (known.isEmpty()) {
                KnownUserStatus status = remote.active() ? KnownUserStatus.ACTIVE : KnownUserStatus.DEACTIVATED;
                KnownUser user = new KnownUser(remote.userId(), customer.issuer(), customer.subject(), status);
                users.save(user);
                return user;
            }
            KnownUser user = known.get();
            if (user.linkIdentity(customer.issuer(), customer.subject())) {
                users.save(user);
                return user;
            }
            if (customer.issuer().equals(user.getIssuer()) && customer.subject().equals(user.getSubject())) {
                return user;   // stored in the meantime
            }
            // user-service and known_users disagree on whose user this is: do not order as them.
            log.warn("user-service maps this login to user {}, but known_users has another identity for them",
                    remote.userId());
            throw OrderRejectedException.customerNotRegistered();
        } catch (DataIntegrityViolationException race) {
            // Someone else stored this user or identity between our read and our write.
            return find(customer).orElseThrow(OrderRejectedException::customerNotRegistered);
        }
    }

    /** The customer's user ID, if a UserRegistered has linked their token identity to one. */
    @Transactional(readOnly = true)
    public Optional<Long> userIdOf(Customer customer) {
        return find(customer).map(KnownUser::getUserId);
    }

    private Optional<KnownUser> find(Customer customer) {
        return users.findByIssuerAndSubject(customer.issuer(), customer.subject());
    }

    /**
     * UserRegistered: adds the user with their Keycloak identity. A user known
     * already, e.g. through an earlier UserDeactivated, gets the identity
     * filled in and keeps their status.
     */
    @Transactional
    public void registerUser(UUID eventId, long userId, String issuer, String subject, String status) {
        if (alreadyHandled(eventId, UserRegistered.TYPE)) {
            return;
        }
        Optional<KnownUser> known = users.findById(userId);
        if (known.isEmpty()) {
            users.save(new KnownUser(userId, issuer, subject, statusOf(status)));
        } else if (known.get().linkIdentity(issuer, subject)) {
            users.save(known.get());
        } else {
            log.info("User {} is already known; UserRegistered changes nothing", userId);
        }
        processedEvents.save(new ProcessedEvent(eventId, UserRegistered.TYPE));
    }

    /** UserDeactivated: deactivates the user, adding them if they were not known yet. */
    @Transactional
    public void deactivateUser(UUID eventId, long userId) {
        if (alreadyHandled(eventId, UserDeactivated.TYPE)) {
            return;
        }
        // A UserDeactivated may be the first event seen for a user (e.g. older events expired).
        KnownUser user = users.findById(userId)
                .orElseGet(() -> new KnownUser(userId, KnownUserStatus.DEACTIVATED));
        user.deactivate();
        users.save(user);
        processedEvents.save(new ProcessedEvent(eventId, UserDeactivated.TYPE));
    }

    private boolean alreadyHandled(UUID eventId, String eventType) {
        if (processedEvents.existsById(eventId)) {
            log.info("Skipping {} {}: already handled", eventType, eventId);
            return true;
        }
        return false;
    }

    /** UserRegistered carries ACTIVE today; anything this service does not know counts as ACTIVE. */
    private static KnownUserStatus statusOf(String status) {
        return KnownUserStatus.DEACTIVATED.name().equals(status)
                ? KnownUserStatus.DEACTIVATED
                : KnownUserStatus.ACTIVE;
    }
}
