package com.charron.api.common.web;

import org.junit.jupiter.api.Test;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ProblemDetail;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class OperationalResourceContentionExceptionHandlerTest {

    private final OperationalResourceContentionExceptionHandler handler =
            new OperationalResourceContentionExceptionHandler();

    // ========================================================
    // Operational resource contention
    // ========================================================

    @Test
    void resourceContentionReturnsRetryableConflict() {

        SQLException cause = new SQLException(
                "Internal database lock details",
                "55P03"
        );

        CannotAcquireLockException exception =
                new CannotAcquireLockException(
                        "Database operation failed",
                        cause
                );

        ProblemDetail problem =
                handler.handleLockingFailure(exception);

        assertEquals(409, problem.getStatus());

        assertEquals(
                "Operational Resource Busy",
                problem.getTitle()
        );

        assertNotNull(problem.getProperties());

        assertEquals(
                "OPERATIONAL_RESOURCE_BUSY",
                problem.getProperties().get("code")
        );

        assertEquals(
                Boolean.TRUE,
                problem.getProperties().get("retryable")
        );
    }

    // ========================================================
    // Database deadlock
    // ========================================================

    @Test
    void deadlockReturnsRetryableTransactionConflict() {

        SQLException cause = new SQLException(
                "Internal database deadlock details",
                "40P01"
        );

        PessimisticLockingFailureException exception =
                new PessimisticLockingFailureException(
                        "Database operation failed",
                        cause
                );

        ProblemDetail problem =
                handler.handleLockingFailure(exception);

        assertEquals(409, problem.getStatus());

        assertEquals(
                "Operational Transaction Conflict",
                problem.getTitle()
        );

        assertNotNull(problem.getProperties());

        assertEquals(
                "OPERATIONAL_TRANSACTION_CONFLICT",
                problem.getProperties().get("code")
        );

        assertEquals(
                Boolean.TRUE,
                problem.getProperties().get("retryable")
        );
    }

    // ========================================================
    // Nested exception handling
    // ========================================================

    @Test
    void recognizesNestedSqlState() {

        SQLException sqlException = new SQLException(
                "Resource unavailable",
                "55P03"
        );

        RuntimeException intermediate =
                new RuntimeException(
                        "Intermediate exception",
                        sqlException
                );

        CannotAcquireLockException exception =
                new CannotAcquireLockException(
                        "Database operation failed",
                        intermediate
                );

        ProblemDetail problem =
                handler.handleLockingFailure(exception);

        assertEquals(409, problem.getStatus());

        assertNotNull(problem.getProperties());

        assertEquals(
                "OPERATIONAL_RESOURCE_BUSY",
                problem.getProperties().get("code")
        );
    }

    // ========================================================
    // Chained JDBC exceptions
    // ========================================================

    @Test
    void recognizesChainedSqlException() {

        SQLException first = new SQLException(
                "Intermediate database exception",
                "HY000"
        );

        first.setNextException(
                new SQLException(
                        "Resource unavailable",
                        "55P03"
                )
        );

        CannotAcquireLockException exception =
                new CannotAcquireLockException(
                        "Database operation failed",
                        first
                );

        ProblemDetail problem =
                handler.handleLockingFailure(exception);

        assertEquals(409, problem.getStatus());

        assertNotNull(problem.getProperties());

        assertEquals(
                "OPERATIONAL_RESOURCE_BUSY",
                problem.getProperties().get("code")
        );
    }

    // ========================================================
    // Unrelated database failures
    // ========================================================

    @Test
    void unrelatedSqlStateIsNotMisclassified() {

        SQLException cause = new SQLException(
                "Unrelated database failure",
                "08006"
        );

        PessimisticLockingFailureException exception =
                new PessimisticLockingFailureException(
                        "Database operation failed",
                        cause
                );

        PessimisticLockingFailureException thrown =
                assertThrows(
                        PessimisticLockingFailureException.class,
                        () -> handler.handleLockingFailure(exception)
                );

        assertSame(exception, thrown);
    }

    // ========================================================
    // Missing SQL cause
    // ========================================================

    @Test
    void missingSqlCauseIsNotMisclassified() {

        PessimisticLockingFailureException exception =
                new PessimisticLockingFailureException(
                        "Unclassified locking failure"
                );

        PessimisticLockingFailureException thrown =
                assertThrows(
                        PessimisticLockingFailureException.class,
                        () -> handler.handleLockingFailure(exception)
                );

        assertSame(exception, thrown);
    }

    // ========================================================
    // Internal database information protection
    // ========================================================

    @Test
    void responseDoesNotExposeInternalDatabaseDetails() {

        String internalMessage =
                "Sensitive internal database diagnostic";

        SQLException cause = new SQLException(
                internalMessage,
                "55P03"
        );

        CannotAcquireLockException exception =
                new CannotAcquireLockException(
                        internalMessage,
                        cause
                );

        ProblemDetail problem =
                handler.handleLockingFailure(exception);

        assertNotNull(problem.getDetail());

        assertFalse(
                problem.getDetail().contains(internalMessage)
        );

        assertFalse(
                problem.toString().contains(internalMessage)
        );
    }
}