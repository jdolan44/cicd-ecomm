package com.fantastic.user.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class UserNotFoundException extends RuntimeException
{
    public UserNotFoundException()
    {
        super("No user profile is linked to this identity");
    }

    public UserNotFoundException(Long id)
    {
        super("User with ID " + id + " not found");
    }
}
