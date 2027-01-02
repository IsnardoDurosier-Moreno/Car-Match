package com.dealership.repository;

/**
 * Another user already has this email address, ignoring case (V8: {@code users_email_unique}). A refusal, not a
 * database failure, so it is not a {@link RepositoryException}. The address isn't repeated in the message, so it
 * never reaches a log through it.
 */
public class EmailAlreadyUsedException extends RuntimeException {

    public EmailAlreadyUsedException(Throwable cause) {
        super("This email address is already used by another account", cause);
    }
}
