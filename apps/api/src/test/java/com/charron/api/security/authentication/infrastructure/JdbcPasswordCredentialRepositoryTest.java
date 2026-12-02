package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.PasswordCredentialRepository;
import com.charron.api.security.authentication.domain.PasswordCredential;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcPasswordCredentialRepositoryTest {

    private static final String ORIGINAL_HASH =
            "original-test-password-hash";

    private static final String REPLACEMENT_HASH =
            "replacement-test-password-hash";

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Autowired
    private PasswordCredentialRepository repository;

    @Autowired
    private UserRepository userRepository;

    private UUID userId;

    @BeforeEach
    void setUp() {

        userId = createUser();
    }

    @Test
    void insertsAndRetrievesPasswordCredential() {

        PasswordCredential credential =
                createCredential(userId);

        repository.insert(credential);

        Optional<PasswordCredential> retrieved =
                repository.findByUserId(userId);

        assertTrue(retrieved.isPresent());

        assertEquals(
                credential,
                retrieved.orElseThrow()
        );
    }

    @Test
    void returnsEmptyForUnknownUser() {

        assertTrue(
                repository.findByUserId(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyForUserWithoutCredentials() {

        assertTrue(
                repository.findByUserId(userId)
                        .isEmpty()
        );
    }

    @Test
    void rejectsDuplicateCredentialCreation() {

        repository.insert(
                createCredential(userId)
        );

        assertThrows(
                DuplicateKeyException.class,
                () -> repository.insert(
                        createCredential(userId)
                )
        );
    }

    @Test
    void rejectsCredentialsForNonexistentUser() {

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(
                        createCredential(
                                UUID.randomUUID()
                        )
                )
        );
    }

    @Test
    void maintainsIndependentCredentialsForDifferentUsers() {

        UUID secondUserId = createUser();

        repository.insert(
                createCredential(userId)
        );

        PasswordCredential secondCredential =
                new PasswordCredential(
                        secondUserId,
                        REPLACEMENT_HASH,
                        CREATED_AT,
                        CREATED_AT
                );

        repository.insert(secondCredential);

        assertEquals(
                ORIGINAL_HASH,
                repository.findByUserId(userId)
                        .orElseThrow()
                        .passwordHash()
        );

        assertEquals(
                REPLACEMENT_HASH,
                repository.findByUserId(secondUserId)
                        .orElseThrow()
                        .passwordHash()
        );
    }

    @Test
    void replacesPasswordHashWhenExpectedHashMatches() {

        repository.insert(
                createCredential(userId)
        );

        boolean replaced =
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                );

        assertTrue(replaced);

        PasswordCredential credential =
                repository.findByUserId(userId)
                        .orElseThrow();

        assertEquals(
                REPLACEMENT_HASH,
                credential.passwordHash()
        );

        assertEquals(
                UPDATED_AT,
                credential.updatedAt()
        );
    }

    @Test
    void preservesCreationTimestampDuringReplacement() {

        repository.insert(
                createCredential(userId)
        );

        assertTrue(
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );

        PasswordCredential credential =
                repository.findByUserId(userId)
                        .orElseThrow();

        assertEquals(
                CREATED_AT,
                credential.createdAt()
        );
    }

    @Test
    void rejectsReplacementWhenExpectedHashDoesNotMatch() {

        repository.insert(
                createCredential(userId)
        );

        boolean replaced =
                repository.replacePasswordHash(
                        userId,
                        "incorrect-expected-hash",
                        REPLACEMENT_HASH,
                        UPDATED_AT
                );

        assertFalse(replaced);

        assertEquals(
                ORIGINAL_HASH,
                repository.findByUserId(userId)
                        .orElseThrow()
                        .passwordHash()
        );
    }

    @Test
    void rejectsStaleReplacementTimestamp() {

        repository.insert(
                createCredential(userId)
        );

        assertTrue(
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );

        boolean replaced =
                repository.replacePasswordHash(
                        userId,
                        REPLACEMENT_HASH,
                        "third-password-hash",
                        UPDATED_AT.minusSeconds(1)
                );

        assertFalse(replaced);

        PasswordCredential credential =
                repository.findByUserId(userId)
                        .orElseThrow();

        assertEquals(
                REPLACEMENT_HASH,
                credential.passwordHash()
        );

        assertEquals(
                UPDATED_AT,
                credential.updatedAt()
        );
    }

    @Test
    void rejectsReplacementForNonexistentCredentials() {

        assertFalse(
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsSecondReplacementUsingStaleHash() {

        repository.insert(
                createCredential(userId)
        );

        assertTrue(
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );

        assertFalse(
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        "competing-password-hash",
                        UPDATED_AT.plusSeconds(1)
                )
        );

        assertEquals(
                REPLACEMENT_HASH,
                repository.findByUserId(userId)
                        .orElseThrow()
                        .passwordHash()
        );
    }

    @Test
    void replacementDoesNotAffectOtherUsers() {

        UUID secondUserId = createUser();

        repository.insert(
                createCredential(userId)
        );

        repository.insert(
                createCredential(secondUserId)
        );

        assertTrue(
                repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );

        assertEquals(
                ORIGINAL_HASH,
                repository.findByUserId(secondUserId)
                        .orElseThrow()
                        .passwordHash()
        );
    }

    @Test
    void preservesExactPasswordHashCharacters() {

        String hash =
                "{algorithm}$AbC123xYz";

        repository.insert(
                new PasswordCredential(
                        userId,
                        hash,
                        CREATED_AT,
                        CREATED_AT
                )
        );

        assertEquals(
                hash,
                repository.findByUserId(userId)
                        .orElseThrow()
                        .passwordHash()
        );
    }

    @Test
    void rejectsMissingCredential() {

        assertThrows(
                NullPointerException.class,
                () -> repository.insert(null)
        );
    }

    @Test
    void rejectsMissingLookupUserId() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByUserId(null)
        );
    }

    @Test
    void rejectsMissingReplacementUserId() {

        assertThrows(
                NullPointerException.class,
                () -> repository.replacePasswordHash(
                        null,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingExpectedPasswordHash() {

        assertThrows(
                NullPointerException.class,
                () -> repository.replacePasswordHash(
                        userId,
                        null,
                        REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingReplacementPasswordHash() {

        assertThrows(
                NullPointerException.class,
                () -> repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        null,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsBlankReplacementPasswordHash() {

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        "   ",
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsExcessiveReplacementPasswordHashLength() {

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        "a".repeat(256),
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsReplacementHashWithSurroundingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        " " + REPLACEMENT_HASH,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingReplacementTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> repository.replacePasswordHash(
                        userId,
                        ORIGINAL_HASH,
                        REPLACEMENT_HASH,
                        null
                )
        );
    }

    private UUID createUser() {

        UUID id = UUID.randomUUID();

        userRepository.insert(
                new User(
                        id,
                        id + "@example.com",
                        "Password Credential Test User",
                        UserStatus.ACTIVE,
                        CREATED_AT,
                        CREATED_AT
                )
        );

        return id;
    }

    private PasswordCredential createCredential(
            UUID credentialUserId
    ) {

        return new PasswordCredential(
                credentialUserId,
                ORIGINAL_HASH,
                CREATED_AT,
                CREATED_AT
        );
    }

}