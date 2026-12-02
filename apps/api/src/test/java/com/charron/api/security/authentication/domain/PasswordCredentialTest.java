package com.charron.api.security.authentication.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PasswordCredentialTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String PASSWORD_HASH =
            "test-password-hash";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void createsValidPasswordCredential() {

        PasswordCredential credential =
                createCredential(PASSWORD_HASH);

        assertEquals(USER_ID, credential.userId());
        assertEquals(PASSWORD_HASH, credential.passwordHash());
        assertEquals(CREATED_AT, credential.createdAt());
        assertEquals(UPDATED_AT, credential.updatedAt());
    }

    @Test
    void rejectsMissingUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new PasswordCredential(
                        null,
                        PASSWORD_HASH,
                        CREATED_AT,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingPasswordHash() {

        assertThrows(
                NullPointerException.class,
                () -> createCredential(null)
        );
    }

    @Test
    void rejectsEmptyPasswordHash() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createCredential("")
        );
    }

    @Test
    void rejectsBlankPasswordHash() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createCredential("   ")
        );
    }

    @Test
    void rejectsLeadingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createCredential(" " + PASSWORD_HASH)
        );
    }

    @Test
    void rejectsTrailingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createCredential(PASSWORD_HASH + " ")
        );
    }

    @Test
    void acceptsMaximumPasswordHashLength() {

        String hash = "a".repeat(255);

        PasswordCredential credential =
                createCredential(hash);

        assertEquals(
                255,
                credential.passwordHash().length()
        );
    }

    @Test
    void rejectsExcessivePasswordHashLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createCredential("a".repeat(256))
        );
    }

    @Test
    void rejectsMissingCreationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new PasswordCredential(
                        USER_ID,
                        PASSWORD_HASH,
                        null,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingUpdateTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new PasswordCredential(
                        USER_ID,
                        PASSWORD_HASH,
                        CREATED_AT,
                        null
                )
        );
    }

    @Test
    void rejectsUpdateBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new PasswordCredential(
                        USER_ID,
                        PASSWORD_HASH,
                        CREATED_AT,
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void acceptsEqualCreationAndUpdateTimestamps() {

        PasswordCredential credential =
                new PasswordCredential(
                        USER_ID,
                        PASSWORD_HASH,
                        CREATED_AT,
                        CREATED_AT
                );

        assertEquals(
                credential.createdAt(),
                credential.updatedAt()
        );
    }

    @Test
    void preservesExactPasswordHash() {

        String hash = "{algorithm}$AbC123xYz";

        PasswordCredential credential =
                createCredential(hash);

        assertEquals(
                hash,
                credential.passwordHash()
        );
    }

    @Test
    void redactsPasswordHashFromStringRepresentation() {

        PasswordCredential credential =
                createCredential(PASSWORD_HASH);

        String representation =
                credential.toString();

        assertFalse(
                representation.contains(PASSWORD_HASH)
        );

        assertTrue(
                representation.contains("[REDACTED]")
        );
    }

    @Test
    void retainsNonSensitiveInformationInStringRepresentation() {

        PasswordCredential credential =
                createCredential(PASSWORD_HASH);

        String representation =
                credential.toString();

        assertTrue(
                representation.contains(USER_ID.toString())
        );

        assertTrue(
                representation.contains(CREATED_AT.toString())
        );

        assertTrue(
                representation.contains(UPDATED_AT.toString())
        );
    }

    private PasswordCredential createCredential(
            String passwordHash
    ) {

        return new PasswordCredential(
                USER_ID,
                passwordHash,
                CREATED_AT,
                UPDATED_AT
        );
    }

}