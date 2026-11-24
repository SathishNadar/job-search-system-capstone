package com.jss.auth.exception;

public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException(String identifier) {
        super("User not found with identifier: " + identifier);
    }
}
