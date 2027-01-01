package com.dealership.api;

import com.dealership.api.ApiError.FieldViolation;
import com.dealership.preference.InvalidPreferencesException;
import com.dealership.repository.RepositoryException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Turns exceptions into HTTP responses, all with the {@link ApiError} body. Spring picks the most specific
 * matching method. The status says whose fault it is:
 * <ul>
 *   <li><b>400</b>: the request is wrong (missing field, broken rule, unreadable JSON). Safe to explain in detail.</li>
 *   <li><b>503</b>: the database can't be reached; trying again later may work.</li>
 *   <li><b>500</b>: an unexpected bug.</li>
 * </ul>
 * 5xx details (exception messages, SQL, stack traces) are logged here and never put in the response.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String UNAVAILABLE_MESSAGE =
            "The car catalogue is temporarily unavailable. Please try again later.";
    static final String INTERNAL_MESSAGE = "Something went wrong on our side.";

    /** Shape problems found by @Valid on the request object (e.g. budgetMax missing, a null rating). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldViolation(e.getField(), e.getDefaultMessage()))
                .sorted((a, b) -> a.field().compareTo(b.field()))   // stable order for clients and tests
                .toList();
        return respond(HttpStatus.BAD_REQUEST, ApiError.withViolations(400, "Invalid request", violations));
    }

    /** Business rules broken, found by UserPreferences.build() (e.g. preferredBudgetMin above budgetMax). */
    @ExceptionHandler(InvalidPreferencesException.class)
    public ResponseEntity<ApiError> handleInvalidPreferences(InvalidPreferencesException ex) {
        List<FieldViolation> violations = ex.violations().stream()
                .map(v -> new FieldViolation(v.field(), v.message()))   // the request uses the engine's names
                .toList();
        return respond(HttpStatus.BAD_REQUEST, ApiError.withViolations(400, "Invalid preferences", violations));
    }

    /** The body couldn't be turned into a request object: broken JSON, an unknown enum value, a wrong type. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex) {
        if (ex.getCause() instanceof MismatchedInputException mismatch && !path(mismatch).isEmpty()) {
            String field = path(mismatch);
            String message;
            if (mismatch instanceof InvalidFormatException bad && bad.getTargetType() != null
                    && bad.getTargetType().isEnum()) {
                String allowed = Arrays.stream(bad.getTargetType().getEnumConstants())
                        .map(Object::toString)
                        .collect(Collectors.joining(", "));
                message = "\"" + bad.getValue() + "\" is not one of " + allowed;
            } else if (mismatch instanceof UnrecognizedPropertyException) {
                message = "is not a field of this request (see API.md)";
            } else {
                message = "has the wrong type";
            }
            return respond(HttpStatus.BAD_REQUEST, ApiError.withViolations(400, "Unreadable request",
                    List.of(new FieldViolation(field, message))));
        }
        return respond(HttpStatus.BAD_REQUEST,
                ApiError.of(400, "Unreadable request", "The request body is not valid JSON."));
    }

    /** The database failed. Not the client's fault, and retrying later may work. */
    @ExceptionHandler(RepositoryException.class)
    public ResponseEntity<ApiError> handleRepository(RepositoryException ex) {
        log.error("Database error while handling a request", ex);   // full cause and stack trace, server side only
        return respond(HttpStatus.SERVICE_UNAVAILABLE, ApiError.of(503, "Service unavailable", UNAVAILABLE_MESSAGE));
    }

    /**
     * Everything else. Spring's own MVC exceptions (405 wrong method, 415 wrong content type, ...) carry their
     * status, which is kept; they are the client's mistake, not ours. Anything without one is a bug: 500.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        if (ex instanceof ErrorResponse springError) {
            HttpStatusCode status = springError.getStatusCode();
            String reason = HttpStatus.resolve(status.value()) != null
                    ? HttpStatus.resolve(status.value()).getReasonPhrase() : "Error";
            String detail = springError.getBody().getDetail();
            return respond(status, ApiError.of(status.value(), reason, detail != null ? detail : reason));
        }
        log.error("Unexpected error while handling a request", ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, ApiError.of(500, "Internal error", INTERNAL_MESSAGE));
    }

    /** "vehicleTypes" or "condition": the JSON field names on the way to the bad value, skipping list positions. */
    private static String path(JsonMappingException ex) {
        return ex.getPath().stream()
                .map(JsonMappingException.Reference::getFieldName)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("."));
    }

    private static ResponseEntity<ApiError> respond(HttpStatusCode status, ApiError body) {
        return ResponseEntity.status(status).body(body);
    }
}
