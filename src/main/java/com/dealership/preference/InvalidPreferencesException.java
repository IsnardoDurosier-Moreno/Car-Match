package com.dealership.preference;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The user's preferences break one or more rules, e.g. a minimum above its maximum. Carries every problem
 * found, not just the first, so a form can highlight all bad fields at once.
 * <p>
 * Extends {@link IllegalArgumentException}: it is the caller's input that is wrong, not the program.
 * The API turns it into HTTP 400 (Stage 4, PR 2).
 */
public class InvalidPreferencesException extends IllegalArgumentException {

    /** One broken rule: the {@link UserPreferences} field it concerns and what is wrong with it. */
    public record Violation(String field, String message) {
        @Override
        public String toString() {
            return field + " " + message;
        }
    }

    private final List<Violation> violations;

    public InvalidPreferencesException(List<Violation> violations) {
        super("Invalid preferences: " + violations.stream().map(Violation::toString)
                .collect(Collectors.joining("; ")));
        if (violations.isEmpty()) {
            throw new IllegalArgumentException("At least one violation is required");
        }
        this.violations = List.copyOf(violations);
    }

    public List<Violation> violations() {
        return violations;
    }
}
