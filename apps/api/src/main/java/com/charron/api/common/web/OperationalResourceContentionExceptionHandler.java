package com.charron.api.common.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;

import org.springframework.jdbc.UncategorizedSQLException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class OperationalResourceContentionExceptionHandler {

    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private static final String DEADLOCK_DETECTED = "40P01";

    // ========================================================
    // Operational database contention
    // ========================================================

    @ExceptionHandler({
            PessimisticLockingFailureException.class,
            UncategorizedSQLException.class
    })
    public ProblemDetail handleLockingFailure(
            DataAccessException exception
    ) {

        if (containsSqlState(
                exception,
                LOCK_NOT_AVAILABLE
        )) {

            return resourceBusy();
        }

        if (containsSqlState(
                exception,
                DEADLOCK_DETECTED
        )) {

            return transactionConflict();
        }

        throw exception;
    }

    // ========================================================
    // Resource contention response
    // ========================================================

    private ProblemDetail resourceBusy() {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.CONFLICT,
                        "The selected operational resource is "
                                + "currently involved in another operation. "
                                + "Please retry after that operation completes."
                );

        problem.setTitle(
                "Operational Resource Busy"
        );

        problem.setProperty(
                "code",
                "OPERATIONAL_RESOURCE_BUSY"
        );

        problem.setProperty(
                "retryable",
                true
        );

        return problem;
    }

    // ========================================================
    // Transaction conflict response
    // ========================================================

    private ProblemDetail transactionConflict() {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.CONFLICT,
                        "The operation conflicted with another "
                                + "concurrent transaction. "
                                + "Please retry the operation."
                );

        problem.setTitle(
                "Operational Transaction Conflict"
        );

        problem.setProperty(
                "code",
                "OPERATIONAL_TRANSACTION_CONFLICT"
        );

        problem.setProperty(
                "retryable",
                true
        );

        return problem;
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