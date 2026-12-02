package com.accsaber.backend.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;

@Getter
public class ValidationException extends AccSaberException {

    private final String field;
    private final String detail;

    public ValidationException(String message) {
        super(message, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR");
        this.field = null;
        this.detail = message;
    }

    public ValidationException(String field, String message) {
        super(
                String.format("Validation failed for field '%s': %s", field, message),
                HttpStatus.UNPROCESSABLE_CONTENT,
                "VALIDATION_ERROR");
        this.field = field;
        this.detail = message;
    }
}
