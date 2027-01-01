package com.dealership.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * The one body format for every error response:
 * <pre>
 * {"status": 400, "error": "Invalid preferences", "message": "The request has 1 problem.",
 *  "violations": [{"field": "preferredBudgetMin", "message": "must be at most budgetMax (30000)"}]}
 * </pre>
 * {@code violations} is left out when empty. For 5xx errors {@code message} is always a fixed, generic
 * sentence: details of what failed go to the server log, never to the client.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(int status, String error, String message, List<FieldViolation> violations) {

    /** One problem with one request field, named as the client sent it. */
    public record FieldViolation(String field, String message) {}

    static ApiError of(int status, String error, String message) {
        return new ApiError(status, error, message, List.of());
    }

    static ApiError withViolations(int status, String error, List<FieldViolation> violations) {
        String message = "The request has " + violations.size()
                + (violations.size() == 1 ? " problem." : " problems.");
        return new ApiError(status, error, message, List.copyOf(violations));
    }
}
