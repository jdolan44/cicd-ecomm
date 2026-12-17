package com.fantastic.order.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 422 Unprocessable Content; a number, so it does not depend on the HttpStatus constant's name. */
    static final int UNPROCESSABLE_CONTENT = 422;

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, List<FieldValidationError>> handleDtoValidation(
            MethodArgumentNotValidException ex) {
        List<FieldValidationError> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(error -> new FieldValidationError(
                        error.getField(), error.getDefaultMessage()))
                .toList();

        return Map.of("errors", errors);
    }

    public record FieldValidationError(String field, String message) {}

    /** A body that is not valid JSON, or has a value of the wrong type (19.99 cents). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return Map.of("error", "Malformed request body");
    }

    /** An unknown ?status= value or an order ID that is not a UUID. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return Map.of("error", "Invalid value for '" + ex.getName() + "'");
    }

    @ExceptionHandler(OrderValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleOrderValidation(OrderValidationException ex) {
        return Map.of("error", ex.getMessage());
    }

    /** An unknown or deactivated user, or an unknown, discontinued or unpriced product. */
    @ExceptionHandler(OrderRejectedException.class)
    public ResponseEntity<Map<String, String>> handleOrderRejected(OrderRejectedException ex) {
        return ResponseEntity.status(UNPROCESSABLE_CONTENT)
                .body(Map.of("error", ex.getMessage(), "reason", ex.getReason().name()));
    }

    /** user-service or inventory-service failed or did not answer before the deadline. */
    @ExceptionHandler(DependencyUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> handleDependencyUnavailable(DependencyUnavailableException ex) {
        return Map.of("error", ex.getMessage(), "dependency", ex.getDependency());
    }

    @ExceptionHandler(OrderNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> handleOrderNotFound(OrderNotFoundException ex) {
        return Map.of("error", ex.getMessage());
    }

    /** Cancelling an order that is not CONFIRMED. */
    @ExceptionHandler(OrderConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> handleOrderConflict(OrderConflictException ex) {
        return Map.of("error", ex.getMessage(), "status", ex.getStatus().name());
    }

    /** The order changed (e.g. an inventory event arrived) while this request was changing it. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> handleConcurrentChange(ObjectOptimisticLockingFailureException ex) {
        return Map.of("error", "The order was changed at the same time; read it again and retry");
    }
}
