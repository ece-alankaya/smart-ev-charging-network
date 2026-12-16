package edu.comp301.ev.station.exception;

import org.springframework.http.HttpStatus;

public class StationException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public StationException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
