package edu.comp301.ev.reservation.exception;

public class ReservationException extends RuntimeException {

    private final ErrorCode errorCode;

    public ReservationException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}