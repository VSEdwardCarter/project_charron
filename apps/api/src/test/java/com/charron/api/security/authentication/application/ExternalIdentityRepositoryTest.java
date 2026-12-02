package com.charron.api.security.authentication.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ExternalIdentityTest {

    private static final UUID ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String ISSUER =
            "https://accounts.google.com";

    private static final String SUBJECT =
            "google-subject-123456789";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant AUTHENTICATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void createsValidExternalIdentity() {

        ExternalIdentity identity = createIdentity(
                ISSUER,
                SUBJECT,
                AUTHENTICATED_AT
        );

        assertEquals(ID, identity.id());
        assertEquals(USER_ID, identity.userId());
        assertEquals(ISSUER, identity.issuer());
        assertEquals(SUBJECT, identity.subject());
        assertEquals(CREATED_AT, identity.createdAt());
        assertEquals(
                AUTHENTICATED_AT,
                identity.lastAuthenticatedAt()
        );

        assertTrue(identity.hasAuthenticated());
    }

    @Test
    void permitsIdentityWithoutPriorAuthentication() {

        ExternalIdentity identity = createIdentity(
                ISSUER,
                SUBJECT,
                null
        );

        assertNull(identity.lastAuthenticatedAt());
        assertFalse(identity.hasAuthenticated());
    }

    @Test
    void rejectsMissingIdentityId() {

        assertThrows(
                NullPointerException.class,
                () -> new ExternalIdentity(
                        null,
                        USER_ID,
                        ISSUER,
                        SUBJECT,
                        CREATED_AT,
                        null
                )
        );
    }

    @Test
    void rejectsMissingUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new ExternalIdentity(
                        ID,
                        null,
                        ISSUER,
                        SUBJECT,
                        CREATED_AT,
                        null
                )
        );
    }

    @Test
    void rejectsMissingCreationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new ExternalIdentity(
                        ID,
                        USER_ID,
                        ISSUER,
                        SUBJECT,
                        null,
                        null
                )
        );
    }

    @Test
    void rejectsMissingIssuer() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        null,
                        SUBJECT,
                        null
                )
        );
    }

    @Test
    void rejectsBlankIssuer() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        "   ",
                        SUBJECT,
                        null
                )
        );
    }

    @Test
    void rejectsIssuerWithSurroundingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        " " + ISSUER,
                        SUBJECT,
                        null
                )
        );
    }

    @Test
    void rejectsExcessiveIssuerLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        "a".repeat(513),
                        SUBJECT,
                        null
                )
        );
    }

    @Test
    void rejectsMissingSubject() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        ISSUER,
                        null,
                        null
                )
        );
    }

    @Test
    void rejectsBlankSubject() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        ISSUER,
                        "   ",
                        null
                )
        );
    }

    @Test
    void rejectsSubjectWithSurroundingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        ISSUER,
                        SUBJECT + " ",
                        null
                )
        );
    }

    @Test
    void rejectsExcessiveSubjectLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        ISSUER,
                        "a".repeat(256),
                        null
                )
        );
    }

    @Test
    void rejectsAuthenticationBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createIdentity(
                        ISSUER,
                        SUBJECT,
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void permitsAuthenticationAtCreation() {

        ExternalIdentity identity = createIdentity(
                ISSUER,
                SUBJECT,
                CREATED_AT
        );

        assertTrue(identity.hasAuthenticated());

        assertEquals(
                CREATED_AT,
                identity.lastAuthenticatedAt()
        );
    }

    @Test
    void preservesExactIssuerAndSubject() {

        String issuer =
                "https://example.com/Identity";

        String subject =
                "AbC123xYz";

        ExternalIdentity identity = createIdentity(
                issuer,
                subject,
                null
        );

        assertEquals(issuer, identity.issuer());
        assertEquals(subject, identity.subject());
    }

    private ExternalIdentity createIdentity(
            String issuer,
            String subject,
            Instant authenticatedAt
    ) {

        return new ExternalIdentity(
                ID,
                USER_ID,
                issuer,
                subject,
                CREATED_AT,
                authenticatedAt
        );
    }

}