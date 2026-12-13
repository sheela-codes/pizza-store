package com.pizzastore.service.api;

import com.pizzastore.service.InvalidOrderException;
import com.pizzastore.service.OrderConflictException;
import com.pizzastore.service.OrderNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/** Turns every error into the same JSON shape: { "error": "CODE", "message": "..." }. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(InvalidOrderException.class)
    ResponseEntity<ErrorResponse> invalidOrder(InvalidOrderException e) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_ORDER", e.getMessage());
    }

    /** @Valid failed on the request body (for example a missing or too long name). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> invalidFields(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(fieldError -> fieldError.getDefaultMessage())
                .findFirst()
                .orElse("The request is not valid.");
        return error(HttpStatus.BAD_REQUEST, "INVALID_ORDER", message);
    }

    /** The body is not valid JSON, has a field of the wrong type, or has an unknown field. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> unreadableBody(HttpMessageNotReadableException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnrecognizedPropertyException unknown) {
                return error(HttpStatus.BAD_REQUEST, "INVALID_ORDER",
                        "Unknown field '" + unknown.getPropertyName() + "'.");
            }
        }
        return error(HttpStatus.BAD_REQUEST, "INVALID_ORDER",
                "The request body is missing or is not valid JSON for an order.");
    }

    /** A path variable of the wrong type, e.g. /orders/abc. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> badPathValue(MethodArgumentTypeMismatchException e) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_ORDER", "'" + e.getValue() + "' is not a valid order ID.");
    }

    @ExceptionHandler(OrderNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(OrderNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(OrderConflictException.class)
    ResponseEntity<ErrorResponse> conflict(OrderConflictException e) {
        return error(HttpStatus.CONFLICT, e.code(), e.getMessage());
    }

    /** Lost the @Version race: someone else changed the order between our read and our save. */
    @ExceptionHandler({OptimisticLockingFailureException.class, jakarta.persistence.OptimisticLockException.class})
    ResponseEntity<ErrorResponse> changedConcurrently(Exception e) {
        return error(HttpStatus.CONFLICT, "ORDER_CHANGED_CONCURRENTLY",
                "The order was changed at the same time (for example, the kitchen started it). Get the order and try again.");
    }

    /**
     * Anything else. Spring's own request errors (unknown URL 404, wrong method 405...) keep their status;
     * real bugs become 500 with a generic message, and the details go only to the server log.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception e) {
        if (e instanceof org.springframework.web.ErrorResponse springError) {
            HttpStatusCode status = springError.getStatusCode();
            return error(status, "REQUEST_ERROR", e.getMessage());
        }
        log.error("Unexpected error", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Something went wrong on our side. Please try again.");
    }

    private static ResponseEntity<ErrorResponse> error(HttpStatusCode status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message));
    }
}
