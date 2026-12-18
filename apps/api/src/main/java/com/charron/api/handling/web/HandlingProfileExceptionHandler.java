package com.charron.api.handling.web;

import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice(
        assignableTypes = HandlingProfileController.class
)
public class HandlingProfileExceptionHandler {

    // ========================================================
    // Invalid profile configuration
    // ========================================================

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidConfiguration(
            IllegalArgumentException exception
    ) {

        return problem(

                HttpStatus.BAD_REQUEST,

                "Invalid Handling Duration Profile",

                exception.getMessage(),

                "INVALID_HANDLING_DURATION_PROFILE"
        );
    }

    // ========================================================
    // Missing or inaccessible operational location
    // ========================================================

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleLocationNotFound() {

        return problem(

                HttpStatus.NOT_FOUND,

                "Operational Location Not Found",

                "The requested operational location was not found.",

                "OPERATIONAL_LOCATION_NOT_FOUND"
        );
    }

    // ========================================================
    // Optimistic revision conflict
    // ========================================================

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleRevisionConflict() {

        ProblemDetail result = problem(

                HttpStatus.CONFLICT,

                "Handling Profile Revision Conflict",

                "The handling duration profile has changed. "
                        + "Retrieve the current profile "
                        + "before saving another modification.",

                "HANDLING_PROFILE_REVISION_CHANGED"
        );

        result.setProperty(
                "retryable",
                false
        );

        result.setProperty(
                "refreshRequired",
                true
        );

        return result;
    }

    // ========================================================
    // Standard problem response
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

        result.setProperty(
                "code",
                code
        );

        return result;
    }
}