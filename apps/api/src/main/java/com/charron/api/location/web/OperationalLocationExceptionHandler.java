package com.charron.api.location.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice(
        assignableTypes = OperationalLocationController.class
)
public class OperationalLocationExceptionHandler {

    // ========================================================
    // Request validation
    // ========================================================

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidRequest(
            IllegalArgumentException exception
    ) {

        return problem(
                HttpStatus.BAD_REQUEST,
                "Invalid Operational Location Request",
                exception.getMessage(),
                "INVALID_LOCATION_REQUEST"
        );
    }

    // ========================================================
    // Missing operational location
    // ========================================================

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound() {

        return problem(
                HttpStatus.NOT_FOUND,
                "Operational Location Not Found",
                "The requested operational location was not found.",
                "LOCATION_NOT_FOUND"
        );
    }

    // ========================================================
    // Problem response construction
    // ========================================================

    private ProblemDetail problem(
            HttpStatus status,
            String title,
            String detail,
            String code
    ) {

        ProblemDetail result =
                ProblemDetail.forStatusAndDetail(
                        status,
                        detail
                );

        result.setTitle(title);
        result.setProperty("code", code);

        return result;
    }
}