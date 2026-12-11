package edu.comp301.ev.charging;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

final class ApiFailure extends RuntimeException {
    final int status;
    final String code;

    ApiFailure(int status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }

    static UUID key(String value) {
        try {
            UUID key = UUID.fromString(value);
            if (key.toString().equalsIgnoreCase(value)) {
                return key;
            }
        } catch (IllegalArgumentException ignored) {
            // Return the same error for every invalid key representation.
        }
        throw new ApiFailure(400, "INVALID_REQUEST");
    }

    static ErrorBody body(Clock clock, HttpServletRequest request, int status, String code) {
        String reason = HttpStatus.valueOf(status).getReasonPhrase();
        return new ErrorBody(clock.instant(), status, reason, code, reason, request.getRequestURI());
    }

    record ErrorBody(Instant timestamp, int status, String error, String code, String message, String path) {}
}

@RestControllerAdvice
class ApiErrors {
    private final Clock clock;

    ApiErrors(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(ApiFailure.class)
    ResponseEntity<ApiFailure.ErrorBody> failure(ApiFailure error, HttpServletRequest request) {
        return ResponseEntity.status(error.status)
                .body(ApiFailure.body(clock, request, error.status, error.code));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class, ServletRequestBindingException.class,
            ConstraintViolationException.class, HandlerMethodValidationException.class})
    ResponseEntity<ApiFailure.ErrorBody> invalid(Exception error, HttpServletRequest request) {
        return failure(new ApiFailure(400, "INVALID_REQUEST"), request);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ApiFailure.ErrorBody> unavailable(DataAccessException error, HttpServletRequest request) {
        return failure(new ApiFailure(503, "DEPENDENCY_UNAVAILABLE"), request);
    }
}
