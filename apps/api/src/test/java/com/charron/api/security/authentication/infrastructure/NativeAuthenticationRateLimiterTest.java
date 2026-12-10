package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeAuthenticationRateLimiterTest {

    private static final String EMAIL =
            "developer@example.com";

    private static final String USERNAME =
            "developer";

    private static final String SOURCE =
            "192.0.2.10";

    private UserRepository userRepository;

    private NativeAuthenticationRateLimiter limiter;

    @BeforeEach
    void setUp() {

        userRepository = mock(UserRepository.class);

        limiter = new NativeAuthenticationRateLimiter(
                userRepository
        );
    }

    @Test
    void emailAndUsernameShareAccountLimit() {

        registerUser();

        for (int i = 0; i < 5; i++) {

            String identifier =
                    i % 2 == 0 ? EMAIL : USERNAME;

            assertTrue(attempt(identifier, SOURCE));
        }

        assertFalse(attempt(USERNAME, SOURCE));

        assertFalse(attempt(EMAIL, SOURCE));
    }

    @Test
    void capitalizationDoesNotBypassAccountLimit() {

        registerUser();

        for (int i = 0; i < 5; i++) {

            assertTrue(
                    attempt("DEVELOPER", SOURCE)
            );
        }

        assertFalse(attempt(USERNAME, SOURCE));

        assertFalse(attempt(EMAIL, SOURCE));
    }

    @Test
    void differentSourcesShareKnownAccountLimit() {

        registerUser();

        for (int i = 0; i < 5; i++) {

            assertTrue(
                    attempt(
                            EMAIL,
                            "192.0.2." + (20 + i)
                    )
            );
        }

        assertFalse(
                attempt(USERNAME, "192.0.2.100")
        );
    }

    @Test
    void limitsRepeatedUnknownIdentifier() {

        when(userRepository.findByUsername("unknown"))
                .thenReturn(Optional.empty());

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt("unknown", SOURCE));
        }

        assertFalse(attempt("UNKNOWN", SOURCE));
    }

    @Test
    void independentUnknownIdentifiersHaveSeparateLimits() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt("unknown-one", SOURCE));
        }

        assertFalse(attempt("unknown-one", SOURCE));

        assertTrue(attempt("unknown-two", SOURCE));
    }

    @Test
    void sourceLimitAppliesBeforeIdentityLookup() {

        for (int i = 0; i < 30; i++) {

            assertTrue(
                    attempt("unknown-" + i, SOURCE)
            );
        }

        clearInvocations(userRepository);

        assertFalse(
                attempt("another-identifier", SOURCE)
        );

        verifyNoInteractions(userRepository);
    }

    @Test
    void limitsConcurrentVerificationRequests() {

        int acquired = 0;

        try {

            for (int i = 0; i < 8; i++) {

                assertTrue(
                        limiter.tryAcquire(
                                "unknown-" + i,
                                SOURCE
                        )
                );

                acquired++;
            }

            assertFalse(
                    limiter.tryAcquire(
                            "additional-user",
                            SOURCE
                    )
            );

        } finally {

            for (int i = 0; i < acquired; i++) {
                limiter.release();
            }
        }

        assertTrue(
                attempt("additional-user", SOURCE)
        );
    }

    @Test
    void deniedRequestsDoNotLeakVerificationSlots() {

        for (int i = 0; i < 5; i++) {

            assertTrue(attempt("unknown", SOURCE));
        }

        for (int i = 0; i < 10; i++) {

            assertFalse(attempt("unknown", SOURCE));
        }

        assertTrue(
                attempt("different-user", SOURCE)
        );
    }

    @Test
    void invalidIdentifiersDoNotAccessRepository() {

        assertTrue(attempt(null, SOURCE));

        assertTrue(attempt("   ", SOURCE));

        assertTrue(
                attempt("a".repeat(255), SOURCE)
        );

        verifyNoInteractions(userRepository);
    }

    @Test
    void releasesVerificationSlotWhenLookupFails() {

        when(userRepository.findByUsername("failure"))
                .thenThrow(
                        new IllegalStateException(
                                "Repository unavailable"
                        )
                );

        for (int i = 0; i < 10; i++) {

            assertThrows(
                    IllegalStateException.class,
                    () -> limiter.tryAcquire(
                            "failure",
                            SOURCE
                    )
            );
        }

        assertTrue(
                attempt("different-user", SOURCE)
        );
    }

    private boolean attempt(
            String identifier,
            String source
    ) {

        boolean admitted =
                limiter.tryAcquire(identifier, source);

        if (admitted) {
            limiter.release();
        }

        return admitted;
    }

    private void registerUser() {

        Instant now = Instant.now();

        User user = new User(
                UUID.randomUUID(),
                EMAIL,
                "Test User",
                UserStatus.ACTIVE,
                now,
                now,
                USERNAME,
                "Test",
                "User",
                null
        );

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(user));

        when(userRepository.findByUsername(USERNAME))
                .thenReturn(Optional.of(user));
    }
}