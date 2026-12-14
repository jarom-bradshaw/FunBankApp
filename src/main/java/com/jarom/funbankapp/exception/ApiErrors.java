package com.jarom.funbankapp.exception;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.jarom.funbankapp.dto.ApiResponse;

/**
 * Turns an exception caught in a controller into an error response with the
 * right HTTP status, wrapped in the standard {@link ApiResponse} envelope.
 *
 * <ul>
 *   <li>{@link ResourceNotFoundException} → 404</li>
 *   <li>{@link ForbiddenException} → 403</li>
 *   <li>{@link UnauthorizedException} → 401</li>
 *   <li>{@link IllegalArgumentException} → 400</li>
 *   <li>a plain {@code RuntimeException} thrown as a business rule → mapped
 *       from its message ("not found" → 404, ownership → 403, otherwise 400)</li>
 *   <li>anything else (database errors, bugs) → 500 with a generic message,
 *       so internal details never reach the client</li>
 * </ul>
 */
public final class ApiErrors {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);
    private static final String GENERIC_MESSAGE = "An unexpected error occurred";

    private ApiErrors() {
    }

    public static <T> ResponseEntity<ApiResponse<T>> from(Exception e, String context) {
        HttpStatus status = statusFor(e);
        String detail;
        if (status == HttpStatus.INTERNAL_SERVER_ERROR) {
            log.error("{}: unexpected error", context, e);
            detail = GENERIC_MESSAGE;
        } else {
            detail = e.getMessage();
        }
        return ResponseEntity.status(status).body(ApiResponse.error(context + ": " + detail));
    }

    public static HttpStatus statusFor(Exception e) {
        if (e instanceof ResourceNotFoundException) {
            return HttpStatus.NOT_FOUND;
        }
        if (e instanceof ForbiddenException) {
            return HttpStatus.FORBIDDEN;
        }
        if (e instanceof UnauthorizedException) {
            return HttpStatus.UNAUTHORIZED;
        }
        if (e instanceof IllegalArgumentException) {
            return HttpStatus.BAD_REQUEST;
        }
        // Services throw plain RuntimeExceptions with a message for business-rule
        // failures ("Budget not found", "Cannot delete account with positive balance").
        if (e.getClass() == RuntimeException.class) {
            return statusFromMessage(e.getMessage());
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    static HttpStatus statusFromMessage(String message) {
        if (message == null) {
            return HttpStatus.BAD_REQUEST;
        }
        String m = message.toLowerCase(Locale.ROOT);
        if (m.contains("not found")) {
            return HttpStatus.NOT_FOUND;
        }
        if (m.contains("unauthorized") || m.contains("don't own") || m.contains("access denied")) {
            return HttpStatus.FORBIDDEN;
        }
        return HttpStatus.BAD_REQUEST;
    }
}
