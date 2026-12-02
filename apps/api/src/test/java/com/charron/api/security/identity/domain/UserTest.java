package com.charron.api.security.identity.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UserTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void createsValidUser() {

        User user = createUser(
                "user@example.com",
                "Test User",
                UserStatus.ACTIVE
        );

        assertEquals(USER_ID, user.id());
        assertEquals("user@example.com", user.email());
        assertEquals("Test User", user.displayName());
        assertEquals(UserStatus.ACTIVE, user.status());
        assertEquals(CREATED_AT, user.createdAt());
        assertEquals(UPDATED_AT, user.updatedAt());
        assertTrue(user.isActive());
    }

    @Test
    void trimsEmailAndDisplayName() {

        User user = createUser(
                "  user@example.com  ",
                "  Test User  ",
                UserStatus.ACTIVE
        );

        assertEquals("user@example.com", user.email());
        assertEquals("Test User", user.displayName());
    }

    @Test
    void rejectsMissingUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new User(
                        null,
                        "user@example.com",
                        "Test User",
                        UserStatus.ACTIVE,
                        CREATED_AT,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingEmail() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createUser(
                        null,
                        "Test User",
                        UserStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsBlankEmail() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createUser(
                        "   ",
                        "Test User",
                        UserStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsExcessiveEmailLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createUser(
                        "a".repeat(255),
                        "Test User",
                        UserStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsMissingDisplayName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createUser(
                        "user@example.com",
                        null,
                        UserStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsBlankDisplayName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createUser(
                        "user@example.com",
                        "   ",
                        UserStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsExcessiveDisplayNameLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createUser(
                        "user@example.com",
                        "a".repeat(256),
                        UserStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsMissingStatus() {

        assertThrows(
                NullPointerException.class,
                () -> createUser(
                        "user@example.com",
                        "Test User",
                        null
                )
        );
    }

    @Test
    void rejectsMissingCreationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new User(
                        USER_ID,
                        "user@example.com",
                        "Test User",
                        UserStatus.ACTIVE,
                        null,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingUpdateTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new User(
                        USER_ID,
                        "user@example.com",
                        "Test User",
                        UserStatus.ACTIVE,
                        CREATED_AT,
                        null
                )
        );
    }

    @Test
    void rejectsUpdateBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new User(
                        USER_ID,
                        "user@example.com",
                        "Test User",
                        UserStatus.ACTIVE,
                        CREATED_AT,
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void permitsEqualCreationAndUpdateTimestamps() {

        assertDoesNotThrow(
                () -> new User(
                        USER_ID,
                        "user@example.com",
                        "Test User",
                        UserStatus.ACTIVE,
                        CREATED_AT,
                        CREATED_AT
                )
        );
    }

    @Test
    void suspendedUserIsNotActive() {

        assertFalse(
                createUser(
                        "user@example.com",
                        "Test User",
                        UserStatus.SUSPENDED
                ).isActive()
        );
    }

    @Test
    void deactivatedUserIsNotActive() {

        assertFalse(
                createUser(
                        "user@example.com",
                        "Test User",
                        UserStatus.DEACTIVATED
                ).isActive()
        );
    }

    private User createUser(
            String email,
            String displayName,
            UserStatus status
    ) {

        return new User(
                USER_ID,
                email,
                displayName,
                status,
                CREATED_AT,
                UPDATED_AT
        );
    }
}