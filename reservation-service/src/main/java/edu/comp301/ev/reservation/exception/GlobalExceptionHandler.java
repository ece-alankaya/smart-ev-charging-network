package edu.comp301.ev.reservation.exception;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.sql.SQLException;
import java.time.Instant;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ReservationException.class)
    public ResponseEntity<ApiError> handleReservationException(
            ReservationException ex,
            HttpServletRequest request
    ) {

        HttpStatus status = switch (ex.getErrorCode()) {

            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;

            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;

            case FORBIDDEN -> HttpStatus.FORBIDDEN;

            case NOT_FOUND -> HttpStatus.NOT_FOUND;

            case DEPENDENCY_UNAVAILABLE ->
                    HttpStatus.SERVICE_UNAVAILABLE;

            case INTERNAL_ERROR ->
                    HttpStatus.INTERNAL_SERVER_ERROR;

            case POINT_UNAVAILABLE,
                 RESERVATION_OVERLAP,
                 POINT_IN_USE,
                 INVALID_RESERVATION_STATE,
                 OUTSIDE_RESERVATION_WINDOW,
                 SESSION_MISMATCH,
                 START_ABORTED,
                 IDEMPOTENCY_KEY_REUSED ->
                    HttpStatus.CONFLICT;
        };

        return buildResponse(
                status,
                ex.getErrorCode(),
                ex.getMessage(),
                request
        );
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, org.springframework.web.bind.ServletRequestBindingException.class, org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class, org.springframework.web.method.annotation.HandlerMethodValidationException.class, org.springframework.http.converter.HttpMessageNotReadableException.class})
    public ResponseEntity<ApiError> handleValidationException(
            Exception ex,
            HttpServletRequest request
    ) {

        return buildResponse(
                HttpStatus.BAD_REQUEST,
                ErrorCode.INVALID_REQUEST,
                "Request validation failed.",
                request
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethod(HttpRequestMethodNotSupportedException ex,
                                                  HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).headers(ex.getHeaders())
                .body(error(HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.INVALID_REQUEST,
                        "Request method is not supported.", request));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> handleMediaType(HttpMediaTypeNotSupportedException ex,
                                                     HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).headers(ex.getHeaders())
                .body(error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.INVALID_REQUEST,
                        "Request content type is not supported.", request));
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiError> handleNotFound(Exception ex, HttpServletRequest request) {
        return buildResponse(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Resource not found.", request);
    }

    private static boolean isTemporaryDatabaseFailure(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof TransientDataAccessException || cause instanceof RecoverableDataAccessException
                    || cause instanceof CannotGetJdbcConnectionException
                    || cause instanceof org.hibernate.exception.JDBCConnectionException) {
                return true;
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                String state = sql.getSQLState();
                if (state.startsWith("08") || state.startsWith("40") || state.equals("55P03")
                        || state.equals("53300") || state.equals("57P01") || state.equals("57P03")) {
                    return true;
                }
            }
        }
        return false;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpectedException(
            Exception ex,
            HttpServletRequest request
    ) {

        if (isTemporaryDatabaseFailure(ex)) {
            logger.warn("Reservation database temporarily unavailable");
            return buildResponse(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Reservation database temporarily unavailable.", request);
        }
        logger.error("Unexpected reservation service error ({})", ex.getClass().getSimpleName());

        return buildResponse(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred.",
                request
        );
    }

    private ResponseEntity<ApiError> buildResponse(
            HttpStatus status,
            ErrorCode errorCode,
            String message,
            HttpServletRequest request
    ) {

        return ResponseEntity.status(status).body(error(status, errorCode, message, request));
    }

    private ApiError error(HttpStatus status, ErrorCode errorCode, String message, HttpServletRequest request) {
        return new ApiError(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                errorCode.name(),
                message,
                request.getRequestURI()
        );


    }
}