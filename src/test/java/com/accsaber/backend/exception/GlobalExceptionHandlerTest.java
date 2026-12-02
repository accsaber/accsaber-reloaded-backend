package com.accsaber.backend.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.response.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;

class GlobalExceptionHandlerTest {

    @Test
    void aServiceValidationErrorNamesItsField() {
        ErrorResponse body = new GlobalExceptionHandler()
                .handleFieldValidation(new ValidationException("url", "did not answer"),
                        mock(HttpServletRequest.class))
                .getBody();

        assertThat(body.getStatus()).isEqualTo(422);
        assertThat(body.getFieldErrors()).singleElement()
                .satisfies(error -> {
                    assertThat(error.getField()).isEqualTo("url");
                    assertThat(error.getMessage()).isEqualTo("did not answer");
                });
    }
}
