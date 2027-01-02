package com.dealership.repository;

import java.util.UUID;

/** No user has this public id (deleted, or never existed), so nothing can be stored for them. */
public class UnknownUserException extends RuntimeException {

    public UnknownUserException(UUID publicId) {
        super("No user with id " + publicId);
    }
}
