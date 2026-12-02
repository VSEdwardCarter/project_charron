package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.ExternalIdentity;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import com.charron.api.security.identity.infrastructure.JdbcUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcExternalIdentityRepositoryTest {

    @Autowired
    private JdbcExternalIdentityRepository repository;

    @Autowired
    private JdbcUserRepository userRepository;

    private static final String GOOGLE_ISSUER =
            "https://accounts.google.com";

    private static final String MICROSOFT_ISSUER =
            "https://login.microsoftonline.com/"
                    + "example-tenant/v2.0";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant AUTHENTICATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void insertsAndRetrievesExternalIdentity() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                AUTHENTICATED_AT
        );

        repository.insert(identity);

        ExternalIdentity restored =
                repository.findById(identity.id())
                        .orElseThrow();

        assertEquals(identity, restored);
    }

    @Test
    void preservesNullAuthenticationTimestamp() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        ExternalIdentity restored =
                repository.findById(identity.id())
                        .orElseThrow();

        assertNull(restored.lastAuthenticatedAt());
        assertFalse(restored.hasAuthenticated());
    }

    @Test
    void resolvesIdentityByIssuerAndSubject() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        assertEquals(
                identity,
                repository.findByIssuerAndSubject(
                        identity.issuer(),
                        identity.subject()
                ).orElseThrow()
        );
    }

    @Test
    void identityResolutionIsCaseSensitive() {

        User user = createUser();

        ExternalIdentity identity =
                new ExternalIdentity(
                        UUID.randomUUID(),
                        user.id(),
                        GOOGLE_ISSUER,
                        "AbC123xYz",
                        CREATED_AT,
                        null
                );

        repository.insert(identity);

        assertTrue(
                repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        "abc123xyz"
                ).isEmpty()
        );

        assertTrue(
                repository.findByIssuerAndSubject(
                        "https://ACCOUNTS.GOOGLE.COM",
                        identity.subject()
                ).isEmpty()
        );

        assertEquals(
                identity,
                repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        "AbC123xYz"
                ).orElseThrow()
        );
    }

    @Test
    void supportsMultipleProvidersForOneUser() {

        User user = createUser();

        ExternalIdentity googleIdentity =
                createIdentity(
                        user,
                        GOOGLE_ISSUER,
                        null
                );

        ExternalIdentity microsoftIdentity =
                createIdentity(
                        user,
                        MICROSOFT_ISSUER,
                        null
                );

        repository.insert(googleIdentity);
        repository.insert(microsoftIdentity);

        List<ExternalIdentity> identities =
                repository.findByUserId(user.id());

        assertEquals(2, identities.size());
        assertTrue(identities.contains(googleIdentity));
        assertTrue(identities.contains(microsoftIdentity));
    }

    @Test
    void permitsSameSubjectFromDifferentIssuers() {

        User first = createUser();
        User second = createUser();

        String subject = UUID.randomUUID().toString();

        ExternalIdentity googleIdentity =
                new ExternalIdentity(
                        UUID.randomUUID(),
                        first.id(),
                        GOOGLE_ISSUER,
                        subject,
                        CREATED_AT,
                        null
                );

        ExternalIdentity microsoftIdentity =
                new ExternalIdentity(
                        UUID.randomUUID(),
                        second.id(),
                        MICROSOFT_ISSUER,
                        subject,
                        CREATED_AT,
                        null
                );

        repository.insert(googleIdentity);
        repository.insert(microsoftIdentity);

        assertEquals(
                googleIdentity,
                repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        subject
                ).orElseThrow()
        );

        assertEquals(
                microsoftIdentity,
                repository.findByIssuerAndSubject(
                        MICROSOFT_ISSUER,
                        subject
                ).orElseThrow()
        );
    }

    @Test
    void userLookupExcludesOtherUsers() {

        User first = createUser();
        User second = createUser();

        ExternalIdentity firstIdentity =
                createIdentity(
                        first,
                        GOOGLE_ISSUER,
                        null
                );

        ExternalIdentity secondIdentity =
                createIdentity(
                        second,
                        GOOGLE_ISSUER,
                        null
                );

        repository.insert(firstIdentity);
        repository.insert(secondIdentity);

        assertEquals(
                List.of(firstIdentity),
                repository.findByUserId(first.id())
        );

        assertEquals(
                List.of(secondIdentity),
                repository.findByUserId(second.id())
        );
    }

    @Test
    void returnsEmptyForUnknownIdentityId() {

        assertTrue(
                repository.findById(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyForUnknownIssuerAndSubject() {

        assertTrue(
                repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        UUID.randomUUID().toString()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyListForUnknownUser() {

        assertTrue(
                repository.findByUserId(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void rejectsDuplicateIdentityId() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        ExternalIdentity duplicate =
                new ExternalIdentity(
                        identity.id(),
                        user.id(),
                        GOOGLE_ISSUER,
                        UUID.randomUUID().toString(),
                        CREATED_AT,
                        null
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsSameExternalIdentityForDifferentUsers() {

        User first = createUser();
        User second = createUser();

        ExternalIdentity identity = createIdentity(
                first,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        ExternalIdentity duplicate =
                new ExternalIdentity(
                        UUID.randomUUID(),
                        second.id(),
                        identity.issuer(),
                        identity.subject(),
                        CREATED_AT,
                        null
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsExternalIdentityForUnknownUser() {

        ExternalIdentity identity =
                new ExternalIdentity(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        GOOGLE_ISSUER,
                        UUID.randomUUID().toString(),
                        CREATED_AT,
                        null
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(identity)
        );
    }

    @Test
    void recordsFirstSuccessfulAuthentication() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        assertTrue(
                repository.recordSuccessfulAuthentication(
                        identity.id(),
                        AUTHENTICATED_AT
                )
        );

        ExternalIdentity restored =
                repository.findById(identity.id())
                        .orElseThrow();

        assertEquals(
                AUTHENTICATED_AT,
                restored.lastAuthenticatedAt()
        );

        assertTrue(restored.hasAuthenticated());
    }

    @Test
    void advancesAuthenticationTimestamp() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                AUTHENTICATED_AT
        );

        repository.insert(identity);

        Instant later =
                AUTHENTICATED_AT.plusSeconds(60);

        assertTrue(
                repository.recordSuccessfulAuthentication(
                        identity.id(),
                        later
                )
        );

        assertEquals(
                later,
                repository.findById(identity.id())
                        .orElseThrow()
                        .lastAuthenticatedAt()
        );
    }

    @Test
    void rejectsOlderAuthenticationTimestamp() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                AUTHENTICATED_AT
        );

        repository.insert(identity);

        assertFalse(
                repository.recordSuccessfulAuthentication(
                        identity.id(),
                        AUTHENTICATED_AT.minusSeconds(1)
                )
        );

        assertEquals(
                AUTHENTICATED_AT,
                repository.findById(identity.id())
                        .orElseThrow()
                        .lastAuthenticatedAt()
        );
    }

    @Test
    void rejectsAuthenticationBeforeIdentityCreation() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        assertFalse(
                repository.recordSuccessfulAuthentication(
                        identity.id(),
                        CREATED_AT.minusSeconds(1)
                )
        );

        assertNull(
                repository.findById(identity.id())
                        .orElseThrow()
                        .lastAuthenticatedAt()
        );
    }

    @Test
    void permitsEqualAuthenticationTimestamp() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                AUTHENTICATED_AT
        );

        repository.insert(identity);

        assertTrue(
                repository.recordSuccessfulAuthentication(
                        identity.id(),
                        AUTHENTICATED_AT
                )
        );

        assertEquals(
                AUTHENTICATED_AT,
                repository.findById(identity.id())
                        .orElseThrow()
                        .lastAuthenticatedAt()
        );
    }

    @Test
    void returnsFalseWhenUpdatingUnknownIdentity() {

        assertFalse(
                repository.recordSuccessfulAuthentication(
                        UUID.randomUUID(),
                        AUTHENTICATED_AT
                )
        );
    }

    @Test
    void authenticationUpdatePreservesIdentityAssociation() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        assertTrue(
                repository.recordSuccessfulAuthentication(
                        identity.id(),
                        AUTHENTICATED_AT
                )
        );

        ExternalIdentity restored =
                repository.findById(identity.id())
                        .orElseThrow();

        assertEquals(identity.id(), restored.id());
        assertEquals(identity.userId(), restored.userId());
        assertEquals(identity.issuer(), restored.issuer());
        assertEquals(identity.subject(), restored.subject());
        assertEquals(identity.createdAt(), restored.createdAt());
    }

    @Test
    void repeatedAuthenticationDoesNotCreateAdditionalRecords() {

        User user = createUser();

        ExternalIdentity identity = createIdentity(
                user,
                GOOGLE_ISSUER,
                null
        );

        repository.insert(identity);

        for (int i = 1; i <= 10; i++) {

            assertTrue(
                    repository.recordSuccessfulAuthentication(
                            identity.id(),
                            CREATED_AT.plusSeconds(i)
                    )
            );
        }

        List<ExternalIdentity> identities =
                repository.findByUserId(user.id());

        assertEquals(1, identities.size());

        assertEquals(
                CREATED_AT.plusSeconds(10),
                identities.getFirst().lastAuthenticatedAt()
        );
    }

    @Test
    void rejectsInvalidIdentityLookupValues() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByIssuerAndSubject(
                        null,
                        "subject"
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        null
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByIssuerAndSubject(
                        "   ",
                        "subject"
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        "   "
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER + " ",
                        "subject"
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        " subject"
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByIssuerAndSubject(
                        "a".repeat(513),
                        "subject"
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByIssuerAndSubject(
                        GOOGLE_ISSUER,
                        "a".repeat(256)
                )
        );
    }

    @Test
    void rejectsNullRepositoryArguments() {

        assertThrows(
                NullPointerException.class,
                () -> repository.insert(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> repository.findById(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> repository.findByUserId(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> repository.recordSuccessfulAuthentication(
                        null,
                        AUTHENTICATED_AT
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> repository.recordSuccessfulAuthentication(
                        UUID.randomUUID(),
                        null
                )
        );
    }

    private User createUser() {

        UUID id = UUID.randomUUID();

        User user = new User(
                id,
                id + "@example.com",
                "Authentication Test User",
                UserStatus.ACTIVE,
                CREATED_AT,
                CREATED_AT
        );

        userRepository.insert(user);

        return user;
    }

    private ExternalIdentity createIdentity(
            User user,
            String issuer,
            Instant authenticatedAt
    ) {

        return new ExternalIdentity(
                UUID.randomUUID(),
                user.id(),
                issuer,
                UUID.randomUUID().toString(),
                CREATED_AT,
                authenticatedAt
        );
    }

}