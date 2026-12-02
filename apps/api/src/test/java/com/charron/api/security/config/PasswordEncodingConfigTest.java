package com.charron.api.security.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

class PasswordEncodingConfigTest {

    private static final String PASSWORD =
            "Example test passphrase 123!";

    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {

        passwordEncoder =
                new PasswordEncodingConfig()
                        .passwordEncoder();
    }

    @Test
    void encodesPasswordUsingArgon2id() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertTrue(
                encoded.startsWith(
                        "{argon2id}$argon2id$"
                )
        );
    }

    @Test
    void doesNotStorePlaintextPassword() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertNotEquals(PASSWORD, encoded);

        assertFalse(encoded.contains(PASSWORD));
    }

    @Test
    void verifiesCorrectPassword() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertTrue(
                passwordEncoder.matches(
                        PASSWORD,
                        encoded
                )
        );
    }

    @Test
    void rejectsIncorrectPassword() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertFalse(
                passwordEncoder.matches(
                        "incorrect-password",
                        encoded
                )
        );
    }

    @Test
    void generatesIndependentSaltForEachEncoding() {

        String first =
                passwordEncoder.encode(PASSWORD);

        String second =
                passwordEncoder.encode(PASSWORD);

        assertNotEquals(first, second);

        assertTrue(
                passwordEncoder.matches(
                        PASSWORD,
                        first
                )
        );

        assertTrue(
                passwordEncoder.matches(
                        PASSWORD,
                        second
                )
        );
    }

    @Test
    void encodedPasswordFitsDatabaseColumn() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertTrue(encoded.length() <= 255);
    }

    @Test
    void usesConfiguredMemoryIterationsAndParallelism() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertTrue(
                encoded.contains(
                        "m=19456,t=2,p=1"
                )
        );
    }

    @Test
    void preservesPasswordWhitespace() {

        String password =
                "  whitespace-sensitive password  ";

        String encoded =
                passwordEncoder.encode(password);

        assertTrue(
                passwordEncoder.matches(
                        password,
                        encoded
                )
        );

        assertFalse(
                passwordEncoder.matches(
                        password.strip(),
                        encoded
                )
        );
    }

    @Test
    void preservesPasswordCase() {

        String encoded =
                passwordEncoder.encode(
                        "CaseSensitivePassword123"
                );

        assertFalse(
                passwordEncoder.matches(
                        "casesensitivepassword123",
                        encoded
                )
        );
    }

    @Test
    void supportsLongPasswordsWithoutTruncation() {

        String commonPrefix =
                "a".repeat(100);

        String password =
                commonPrefix + "first-suffix";

        String encoded =
                passwordEncoder.encode(password);

        assertTrue(
                passwordEncoder.matches(
                        password,
                        encoded
                )
        );

        assertFalse(
                passwordEncoder.matches(
                        commonPrefix + "second-suffix",
                        encoded
                )
        );
    }

    @Test
    void supportsUnicodePasswords() {

        String password =
                "CHARRON-密碼-Test-123";

        String encoded =
                passwordEncoder.encode(password);

        assertTrue(
                passwordEncoder.matches(
                        password,
                        encoded
                )
        );
    }

    @Test
    void rejectsUnsupportedHashingAlgorithm() {

        assertThrows(
                IllegalArgumentException.class,
                () -> passwordEncoder.matches(
                        PASSWORD,
                        "{unsupported}invalid-hash"
                )
        );
    }

    @Test
    void currentHashDoesNotRequireUpgrade() {

        String encoded =
                passwordEncoder.encode(PASSWORD);

        assertFalse(
                passwordEncoder.upgradeEncoding(
                        encoded
                )
        );
    }

}