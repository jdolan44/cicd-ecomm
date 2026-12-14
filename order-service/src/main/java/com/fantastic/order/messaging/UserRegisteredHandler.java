package com.fantastic.order.messaging;

import com.fantastic.order.service.KnownUserService;
import org.springframework.stereotype.Component;

@Component
public class UserRegisteredHandler implements OrderUserHandler<UserRegistered> {

    private final KnownUserService users;

    public UserRegisteredHandler(KnownUserService users) {
        this.users = users;
    }

    @Override
    public String eventType() {
        return UserRegistered.TYPE;
    }

    @Override
    public Class<UserRegistered> eventClass() {
        return UserRegistered.class;
    }

    @Override
    public void handle(UserRegistered event) {
        var payload = event.payload();
        users.registerUser(event.eventId(), payload.userId(), payload.issuer(), payload.subject(),
                payload.status());
    }
}
