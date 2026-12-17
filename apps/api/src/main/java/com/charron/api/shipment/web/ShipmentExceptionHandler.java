package com.charron.api.shipment.web;

import com.charron.api.shipment.application.ShipmentLifecycleConflictException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;
import java.util.NoSuchElementException;

@RestControllerAdvice(
        assignableTypes = ShipmentController.class
)
public class ShipmentExceptionHandler {

    // ========================================================
    // Request validation
    // ========================================================

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidRequest(
            IllegalArgumentException exception
    ) {

        return problem(
                HttpStatus.BAD_REQUEST,
                "Invalid Shipment Request",
                exception.getMessage(),
                "INVALID_SHIPMENT_REQUEST"
        );
    }

    // ========================================================
    // Missing shipment
    // ========================================================

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound() {

        return problem(
                HttpStatus.NOT_FOUND,
                "Shipment Not Found",
                "The requested shipment was not found.",
                "SHIPMENT_NOT_FOUND"
        );
    }

    // ========================================================
    // Stale demand revision
    // ========================================================

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleRevisionConflict() {

        ProblemDetail problem = problem(
                HttpStatus.CONFLICT,
                "Shipment Demand Revision Conflict",
                "The shipment demand has changed. "
                        + "Retrieve the current shipment "
                        + "before submitting another modification.",
                "SHIPMENT_DEMAND_REVISION_CHANGED"
        );

        problem.setProperty("retryable", false);
        problem.setProperty("refreshRequired", true);

        return problem;
    }

    // ========================================================
    // Invalid lifecycle transition
    // ========================================================

    @ExceptionHandler(ShipmentLifecycleConflictException.class)
    public ProblemDetail handleLifecycleConflict(
            ShipmentLifecycleConflictException exception
    ) {

        ProblemDetail problem = problem(
                HttpStatus.CONFLICT,
                "Shipment Lifecycle Conflict",
                exception.getMessage(),
                "SHIPMENT_LIFECYCLE_CONFLICT"
        );

        problem.setProperty("retryable", false);

        return problem;
    }

    // ========================================================
    // Persistence constraint violations
    // ========================================================

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleIntegrityViolation(
            DataIntegrityViolationException exception
    ) {

        if (containsSqlState(exception, "23503")) {

            return problem(
                    HttpStatus.BAD_REQUEST,
                    "Invalid Shipment Resource",
                    "One or more referenced cargo or location "
                            + "resources are unavailable.",
                    "INVALID_SHIPMENT_RESOURCE"
            );
        }

        if (containsSqlState(exception, "23505")) {

            return problem(
                    HttpStatus.CONFLICT,
                    "Shipment Data Conflict",
                    "The shipment conflicts with an existing "
                            + "reference or identity.",
                    "SHIPMENT_DATA_CONFLICT"
            );
        }

        if (containsSqlState(exception, "23514")) {

            return problem(
                    HttpStatus.BAD_REQUEST,
                    "Invalid Shipment Data",
                    "The shipment violates a required "
                            + "data constraint.",
                    "INVALID_SHIPMENT_DATA"
            );
        }

        throw exception;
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

    // ========================================================
    // SQL state resolution
    // ========================================================

    private boolean containsSqlState(
            Throwable throwable,
            String expectedSqlState
    ) {

        Throwable current = throwable;

        while (current != null) {

            if (current instanceof SQLException sqlException) {

                SQLException sql = sqlException;

                while (sql != null) {

                    if (expectedSqlState.equals(
                            sql.getSQLState()
                    )) {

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