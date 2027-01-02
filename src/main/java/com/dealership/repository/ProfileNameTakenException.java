package com.dealership.repository;

/**
 * The user already has a profile with this name, ignoring case (V8: {@code preference_profiles_name_unique}).
 * A refusal, not a database failure, so it is not a {@link RepositoryException}.
 */
public class ProfileNameTakenException extends RuntimeException {

    public ProfileNameTakenException(String name, Throwable cause) {
        super("You already have a profile named \"" + name + "\"", cause);
    }
}
