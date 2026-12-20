package com.charron.api.commercial.web;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;
import java.util.NoSuchElementException;

@RestControllerAdvice(
        assignableTypes = CommercialTransportationController.class
)
public class CommercialTransportationExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleInvalidRequest(
            IllegalArgumentException exception
    ) {

        return response(
                problem(

                        HttpStatus.BAD_REQUEST,

                        "Invalid Commercial Request",

                        exception.getMessage(),

                        "INVALID_COMMERCIAL_REQUEST"
                )
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleMalformedRequest() {

        return response(
                problem(

                        HttpStatus.BAD_REQUEST,

                        "Invalid Commercial Request",

                        "Commercial request data could not be interpreted.",

                        "INVALID_COMMERCIAL_REQUEST"
                )
        );
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ProblemDetail> handleNotFound() {

        return response(
                problem(

                        HttpStatus.NOT_FOUND,

                        "Commercial Resource Not Found",

                        "The requested resource is unavailable.",

                        "COMMERCIAL_RESOURCE_NOT_FOUND"
                )
        );
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleRevisionConflict() {

        ProblemDetail problem = problem(

                HttpStatus.CONFLICT,

                "Commercial Revision Conflict",

                "The shipment or commercial record has changed. "
                        + "Refresh the current record before submitting "
                        + "another modification.",

                "COMMERCIAL_REVISION_CONFLICT"
        );

        problem.setProperty("retryable", false);

        problem.setProperty("refreshRequired", true);

        return response(problem);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrityViolation(
            DataIntegrityViolationException exception
    ) {

        if (containsSqlState(exception, "23503")) {

            return response(
                    problem(

                            HttpStatus.BAD_REQUEST,

                            "Invalid Commercial Resource",

                            "One or more referenced resources "
                                    + "are unavailable.",

                            "INVALID_COMMERCIAL_RESOURCE"
                    )
            );
        }

        if (containsSqlState(exception, "23505")) {

            return response(
                    problem(

                            HttpStatus.CONFLICT,

                            "Commercial Data Conflict",

                            "The commercial record conflicts "
                                    + "with an existing identity "
                                    + "or revision.",

                            "COMMERCIAL_DATA_CONFLICT"
                    )
            );
        }

        if (containsSqlState(exception, "23514")
                || containsSqlState(exception, "23502")
                || containsSqlState(exception, "22001")
                || containsSqlState(exception, "22003")) {

            return response(
                    problem(

                            HttpStatus.BAD_REQUEST,

                            "Invalid Commercial Data",

                            "The commercial record violates "
                                    + "a required data constraint.",

                            "INVALID_COMMERCIAL_DATA"
                    )
            );
        }

        throw exception;
    }

    private static ProblemDetail problem(

            HttpStatus status,

            String title,

            String detail,

            String code

    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        status,
                        detail
                );

        problem.setTitle(title);

        problem.setProperty("code", code);

        return problem;
    }

    private static ResponseEntity<ProblemDetail> response(
            ProblemDetail problem
    ) {

        return ResponseEntity.status(
                        problem.getStatus()
                )
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }

    private static boolean containsSqlState(

            Throwable throwable,

            String expected

    ) {

        Throwable current = throwable;

        while (current != null) {

            if (current instanceof SQLException exception) {

                SQLException sql = exception;

                while (sql != null) {

                    if (expected.equals(sql.getSQLState())) {

                        return true;
                    }

                    sql = sql.getNextException();
                }
            }

            current = current.getCause();
        }

        return false;
    }
}