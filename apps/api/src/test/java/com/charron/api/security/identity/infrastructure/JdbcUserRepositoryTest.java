package com.charron.api.security.identity.infrastructure;

import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcUserRepositoryTest {

    @Autowired
    private JdbcUserRepository repository;

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void insertsAndRetrievesUser() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        User restored = repository.findById(user.id())
                .orElseThrow();

        assertEquals(user, restored);
        assertTrue(restored.isActive());
    }

    @Test
    void retrievesUserByEmail() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        assertEquals(
                user,
                repository.findByEmail(user.email())
                        .orElseThrow()
        );
    }

    @Test
    void retrievesUserByEmailIgnoringCapitalization() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        String uppercaseEmail =
                user.email().toUpperCase(Locale.ROOT);

        assertEquals(
                user,
                repository.findByEmail(uppercaseEmail)
                        .orElseThrow()
        );
    }

    @Test
    void trimsEmailLookupInput() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        assertEquals(
                user,
                repository.findByEmail(
                        "  " + user.email() + "  "
                ).orElseThrow()
        );
    }

    @Test
    void returnsEmptyForUnknownUserId() {

        assertTrue(
                repository.findById(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyForUnknownEmail() {

        assertTrue(
                repository.findByEmail(
                        UUID.randomUUID() + "@example.com"
                ).isEmpty()
        );
    }

    @Test
    void preservesSuspendedUserStatus() {

        User user = createUser(UserStatus.SUSPENDED);

        repository.insert(user);

        User restored = repository.findById(user.id())
                .orElseThrow();

        assertEquals(UserStatus.SUSPENDED, restored.status());
        assertFalse(restored.isActive());
    }

    @Test
    void preservesDeactivatedUserStatus() {

        User user = createUser(UserStatus.DEACTIVATED);

        repository.insert(user);

        User restored = repository.findById(user.id())
                .orElseThrow();

        assertEquals(UserStatus.DEACTIVATED, restored.status());
        assertFalse(restored.isActive());
    }

    @Test
    void rejectsDuplicateUserId() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        User duplicate = new User(
                user.id(),
                UUID.randomUUID() + "@example.com",
                "Duplicate User",
                UserStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsDuplicateEmail() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        User duplicate = new User(
                UUID.randomUUID(),
                user.email(),
                "Duplicate User",
                UserStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsDuplicateEmailIgnoringCapitalization() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        User duplicate = new User(
                UUID.randomUUID(),
                user.email().toUpperCase(Locale.ROOT),
                "Duplicate User",
                UserStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsBlankEmailLookup() {

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.findByEmail("   ")
        );
    }

    @Test
    void rejectsNullEmailLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByEmail(null)
        );
    }

    @Test
    void rejectsNullUserIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findById(null)
        );
    }

    @Test
    void rejectsNullUserInsertion() {

        assertThrows(
                NullPointerException.class,
                () -> repository.insert(null)
        );
    }

    @Test
    void persistsExtendedIdentityAttributes() {

        User user = createIndividualUser(
                "user-" + UUID.randomUUID()
        );

        repository.insert(user);

        assertEquals(
                user,
                repository.findById(user.id()).orElseThrow()
        );
    }

    @Test
    void retrievesUserByUsername() {

        User user = createIndividualUser(
                "user-" + UUID.randomUUID()
        );

        repository.insert(user);

        assertEquals(
                user,
                repository.findByUsername(user.username())
                        .orElseThrow()
        );
    }

    @Test
    void retrievesUsernameIgnoringCapitalization() {

        User user = createIndividualUser(
                "user-" + UUID.randomUUID()
        );

        repository.insert(user);

        assertEquals(
                user,
                repository.findByUsername(
                        user.username().toUpperCase(Locale.ROOT)
                ).orElseThrow()
        );
    }

    @Test
    void trimsUsernameLookupInput() {

        User user = createIndividualUser(
                "user-" + UUID.randomUUID()
        );

        repository.insert(user);

        assertEquals(
                user,
                repository.findByUsername(
                        "  " + user.username() + "  "
                ).orElseThrow()
        );
    }

    @Test
    void rejectsDuplicateUsername() {

        String username = "user-" + UUID.randomUUID();

        repository.insert(createIndividualUser(username));

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(
                        createIndividualUser(
                                username.toUpperCase(Locale.ROOT)
                        )
                )
        );
    }

    @Test
    void returnsEmptyForUnknownUsername() {

        assertTrue(
                repository.findByUsername(
                        "unknown-" + UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void preservesLegacyIdentityWithoutUsername() {

        User user = createUser(UserStatus.ACTIVE);

        repository.insert(user);

        User restored = repository.findById(user.id())
                .orElseThrow();

        assertNull(restored.username());
        assertNull(restored.firstName());
        assertNull(restored.lastName());
        assertNull(restored.emailVerifiedAt());
        assertFalse(restored.isEmailVerified());
    }

    @Test
    void preservesEmailVerificationTimestamp() {

        UUID id = UUID.randomUUID();

        User user = new User(
                id,
                id + "@example.com",
                "Individual Test User",
                UserStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT,
                "user-" + id,
                "Individual",
                "User",
                UPDATED_AT
        );

        repository.insert(user);

        User restored = repository.findById(id).orElseThrow();

        assertEquals(UPDATED_AT, restored.emailVerifiedAt());
        assertTrue(restored.isEmailVerified());
    }

    private User createIndividualUser(String username) {

        UUID id = UUID.randomUUID();

        return new User(
                id,
                id + "@example.com",
                "Individual Test User",
                UserStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT,
                username,
                "Individual",
                "User",
                null
        );
    }

    private User createUser(UserStatus status) {

        UUID id = UUID.randomUUID();

        return new User(
                id,
                id + "@example.com",
                "Repository Test User",
                status,
                CREATED_AT,
                UPDATED_AT
        );
    }
}