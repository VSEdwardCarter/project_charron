package com.charron.api.security.identity.application;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class IndividualRegistrationService {

    private static final int MAX_NAME_LENGTH = 100;

    private static final int MAX_EMAIL_LENGTH = 254;

    private static final int MIN_PASSWORD_LENGTH = 15;

    private static final int MAX_PASSWORD_LENGTH = 1024;

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile(
                    "^[^@\\s]+@[^@\\s]+$",
                    Pattern.UNICODE_CHARACTER_CLASS
            );

    private static final Pattern USERNAME_PATTERN =
            Pattern.compile(
                    "^[a-z0-9][a-z0-9._-]{2,63}$"
            );

    private final IndividualRegistrationRepository
            registrationRepository;

    private final PasswordEncoder passwordEncoder;

    public IndividualRegistrationService(
            IndividualRegistrationRepository registrationRepository,
            PasswordEncoder passwordEncoder
    ) {

        this.registrationRepository =
                Objects.requireNonNull(
                        registrationRepository,
                        "Registration repository is required"
                );

        this.passwordEncoder =
                Objects.requireNonNull(
                        passwordEncoder,
                        "Password encoder is required"
                );
    }

    public UUID register(
            String firstName,
            String lastName,
            String email,
            String username,
            String password,
            String passwordConfirmation
    ) {

        String normalizedFirstName = normalizeName(
                firstName,
                "First name"
        );

        String normalizedLastName = normalizeName(
                lastName,
                "Last name"
        );

        String normalizedEmail = normalizeEmail(email);

        String normalizedUsername =
                normalizeUsername(username);

        validatePassword(
                password,
                passwordConfirmation
        );

        String passwordHash =
                passwordEncoder.encode(password);

        try {

            return registrationRepository.register(
                    normalizedFirstName,
                    normalizedLastName,
                    normalizedEmail,
                    normalizedUsername,
                    passwordHash
            );

        } catch (DuplicateKeyException exception) {

            throw new IndividualRegistrationConflictException();
        }
    }

    private String normalizeName(
            String value,
            String fieldName
    ) {

        if (value == null || value.isBlank()) {

            throw new IllegalArgumentException(
                    fieldName + " is required"
            );
        }

        String normalized = value.strip();

        if (normalized.length() > MAX_NAME_LENGTH) {

            throw new IllegalArgumentException(
                    fieldName + " must not exceed 100 characters"
            );
        }

        if (normalized.codePoints().anyMatch(
                Character::isISOControl
        )) {

            throw new IllegalArgumentException(
                    fieldName + " contains invalid characters"
            );
        }

        return normalized;
    }

    private String normalizeEmail(String email) {

        if (email == null || email.isBlank()) {

            throw new IllegalArgumentException(
                    "Email is required"
            );
        }

        String normalized = email.strip()
                .toLowerCase(Locale.ROOT);

        if (normalized.length() > MAX_EMAIL_LENGTH
                || !EMAIL_PATTERN.matcher(normalized).matches()
                || normalized.codePoints().anyMatch(
                Character::isISOControl
        )) {

            throw new IllegalArgumentException(
                    "Invalid email address"
            );
        }

        return normalized;
    }

    private String normalizeUsername(String username) {

        if (username == null || username.isBlank()) {

            throw new IllegalArgumentException(
                    "Username is required"
            );
        }

        String normalized = username.strip()
                .toLowerCase(Locale.ROOT);

        if (!USERNAME_PATTERN.matcher(normalized).matches()) {

            throw new IllegalArgumentException(
                    "Username must contain 3–64 valid characters"
            );
        }

        return normalized;
    }

    private void validatePassword(
            String password,
            String passwordConfirmation
    ) {

        if (password == null || password.isBlank()) {

            throw new IllegalArgumentException(
                    "Password is required"
            );
        }

        if (password.length() < MIN_PASSWORD_LENGTH
                || password.length() > MAX_PASSWORD_LENGTH) {

            throw new IllegalArgumentException(
                    "Password must contain 15–1024 characters"
            );
        }

        if (!password.equals(passwordConfirmation)) {

            throw new IllegalArgumentException(
                    "Passwords do not match"
            );
        }
    }
}