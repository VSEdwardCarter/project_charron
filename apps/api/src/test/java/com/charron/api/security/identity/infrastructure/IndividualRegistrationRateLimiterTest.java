package com.charron.api.security.identity.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IndividualRegistrationRateLimiterTest {

    private static final String SOURCE =
            "192.0.2.10";

    private IndividualRegistrationRateLimiter limiter;

    @BeforeEach
    void setUp() {

        limiter = new IndividualRegistrationRateLimiter();
    }

    @Test
    void admitsRegistrationRequest() {

        assertTrue(attempt(SOURCE));
    }

    @Test
    void limitsRegistrationAttemptsPerSource() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt(SOURCE));
        }

        assertFalse(attempt(SOURCE));
    }

    @Test
    void differentSourcesHaveIndependentLimits() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt(SOURCE));
        }

        assertFalse(attempt(SOURCE));

        assertTrue(attempt("192.0.2.20"));
    }

    @Test
    void sourceWhitespaceDoesNotBypassLimit() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt(SOURCE));
        }

        assertFalse(
                attempt("  " + SOURCE + "  ")
        );
    }

    @Test
    void sourceCapitalizationDoesNotBypassLimit() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt("2001:DB8::10"));
        }

        assertFalse(attempt("2001:db8::10"));
    }

    @Test
    void invalidSourcesShareCommonLimit() {

        assertTrue(attempt(null));

        assertTrue(attempt(""));

        assertTrue(attempt("   "));

        assertTrue(attempt("a".repeat(129)));

        assertTrue(attempt(null));

        assertFalse(attempt(""));
    }

    @Test
    void limitsConcurrentRegistrationOperations() {

        int acquired = 0;

        try {

            assertTrue(
                    limiter.tryAcquire("192.0.2.10")
            );

            acquired++;

            assertTrue(
                    limiter.tryAcquire("192.0.2.20")
            );

            acquired++;

            assertFalse(
                    limiter.tryAcquire("192.0.2.30")
            );

        } finally {

            for (int i = 0; i < acquired; i++) {
                limiter.release();
            }
        }

        assertTrue(attempt("192.0.2.30"));
    }

    @Test
    void deniedRequestsDoNotLeakRegistrationSlots() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt(SOURCE));
        }

        for (int i = 0; i < 10; i++) {

            assertFalse(attempt(SOURCE));
        }

        assertTrue(attempt("192.0.2.20"));

        assertTrue(attempt("192.0.2.30"));
    }

    @Test
    void concurrentRejectionDoesNotConsumeSourceAllowance() {

        int acquired = 0;

        String thirdSource = "192.0.2.30";

        try {

            assertTrue(
                    limiter.tryAcquire("192.0.2.10")
            );

            acquired++;

            assertTrue(
                    limiter.tryAcquire("192.0.2.20")
            );

            acquired++;

            assertFalse(
                    limiter.tryAcquire(thirdSource)
            );

        } finally {

            for (int i = 0; i < acquired; i++) {
                limiter.release();
            }
        }

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt(thirdSource));
        }

        assertFalse(attempt(thirdSource));
    }

    private boolean attempt(String sourceIdentifier) {

        boolean admitted =
                limiter.tryAcquire(sourceIdentifier);

        if (admitted) {
            limiter.release();
        }

        return admitted;
    }
}