package com.fantastic.order.messaging;

import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.MalformedEventException;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps known_users up to date from user-events. Idempotent in the same way as
 * InventoryEventHandler; besides, a UserRegistered never reactivates a user
 * that a UserDeactivated has already deactivated.
 */
@Service
public class UserEventHandler {

    public static final String USER_REGISTERED = "UserRegistered";
    public static final String USER_DEACTIVATED = "UserDeactivated";

    private static final Logger log = LoggerFactory.getLogger(UserEventHandler.class);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record UserPayload(Long userId, String status) {
    }

    private final KnownUserRepository users;
    private final ProcessedEventRepository processed;
    private final JsonMapper json;

    public UserEventHandler(KnownUserRepository users, ProcessedEventRepository processed, JsonMapper json) {
        this.users = users;
        this.processed = processed;
        this.json = json;
    }

    /** @throws MalformedEventException if the message cannot be read */
    @Transactional
    public void handle(String message) {
        IncomingEvent event = IncomingEvent.parse(json, message);
        if (!USER_REGISTERED.equals(event.eventType()) && !USER_DEACTIVATED.equals(event.eventType())) {
            log.debug("Ignoring {} {}", event.eventType(), event.eventId());
            return;
        }
        if (processed.existsById(event.eventId())) {
            log.info("Skipping {} {}: already handled", event.eventType(), event.eventId());
            return;
        }

        UserPayload payload = event.payloadAs(json, UserPayload.class);
        if (payload.userId() == null) {
            throw new MalformedEventException(event.eventType() + " " + event.eventId() + " has no userId");
        }
        if (USER_REGISTERED.equals(event.eventType())) {
            registered(payload);
        } else {
            deactivated(payload.userId());
        }
        processed.save(new ProcessedEvent(event.eventId(), event.eventType()));
    }

    private void registered(UserPayload payload) {
        if (users.existsById(payload.userId())) {
            log.info("User {} is already known; UserRegistered changes nothing", payload.userId());
            return;
        }
        users.save(new KnownUser(payload.userId(), statusOf(payload.status())));
    }

    private void deactivated(long userId) {
        // A UserDeactivated may be the first event seen for a user (e.g. older events expired).
        KnownUser user = users.findById(userId)
                .orElseGet(() -> new KnownUser(userId, KnownUserStatus.DEACTIVATED));
        user.deactivate();
        users.save(user);
    }

    /** UserRegistered carries ACTIVE today; anything this service does not know counts as ACTIVE. */
    private static KnownUserStatus statusOf(String status) {
        return KnownUserStatus.DEACTIVATED.name().equals(status)
                ? KnownUserStatus.DEACTIVATED
                : KnownUserStatus.ACTIVE;
    }
}
