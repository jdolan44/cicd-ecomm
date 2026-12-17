package com.fantastic.order.messaging;

import com.fantastic.order.service.KnownUserService;
import org.springframework.stereotype.Component;

@Component
public class UserDeactivatedHandler implements OrderUserHandler<UserDeactivated> {

    private final KnownUserService users;

    public UserDeactivatedHandler(KnownUserService users) {
        this.users = users;
    }

    @Override
    public String eventType() {
        return UserDeactivated.TYPE;
    }

    @Override
    public Class<UserDeactivated> eventClass() {
        return UserDeactivated.class;
    }

    @Override
    public void handle(UserDeactivated event) {
        users.deactivateUser(event.eventId(), event.payload().userId());
    }
}
