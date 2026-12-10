package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.PasswordCredential;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

import static com.charron.api.security.authentication.application
        .AuthenticationDeniedException.Reason;

@Service
public class NativeAuthenticationService {

    private static final int MAX_IDENTIFIER_LENGTH = 254;

    private static final int MAX_PASSWORD_LENGTH = 1024;

    private final UserRepository userRepository;

    private final PasswordCredentialRepository
            passwordCredentialRepository;

    private final PasswordEncoder passwordEncoder;

    private final String dummyPasswordHash;

    public NativeAuthenticationService(
            UserRepository userRepository,
            PasswordCredentialRepository passwordCredentialRepository,
            PasswordEncoder passwordEncoder
    ) {

        this.userRepository = Objects.requireNonNull(
                userRepository,
                "User repository is required"
        );

        this.passwordCredentialRepository =
                Objects.requireNonNull(
                        passwordCredentialRepository,
                        "Password credential repository is required"
                );

        this.passwordEncoder = Objects.requireNonNull(
                passwordEncoder,
                "Password encoder is required"
        );

        this.dummyPasswordHash =
                passwordEncoder.encode(
                        UUID.randomUUID().toString()
                );
    }

    public User authenticate(
            String identifier,
            String password
    ) {

        validateInput(identifier, password);

        String normalizedIdentifier = identifier.strip();

        User user = (
                normalizedIdentifier.contains("@")
                        ? userRepository.findByEmail(normalizedIdentifier)
                        : userRepository.findByUsername(normalizedIdentifier)
        ).orElse(null);

        if (user == null) {

            performDummyVerification(password);

            throw new AuthenticationDeniedException(
                    Reason.INVALID_CREDENTIALS
            );
        }

        PasswordCredential credential =
                passwordCredentialRepository
                        .findByUserId(user.id())
                        .orElse(null);

        if (credential == null) {

            performDummyVerification(password);

            throw new AuthenticationDeniedException(
                    Reason.PASSWORD_CREDENTIAL_NOT_CONFIGURED
            );
        }

        boolean passwordMatches;

        try {

            passwordMatches = passwordEncoder.matches(
                    password,
                    credential.passwordHash()
            );

        } catch (IllegalArgumentException exception) {

            performDummyVerification(password);

            throw new AuthenticationDeniedException(
                    Reason.INVALID_STORED_PASSWORD_HASH
            );
        }

        if (!passwordMatches) {

            throw new AuthenticationDeniedException(
                    Reason.INVALID_CREDENTIALS
            );
        }

        return switch (user.status()) {

            case ACTIVE -> user;

            case SUSPENDED ->
                    throw new AuthenticationDeniedException(
                            Reason.ACCOUNT_SUSPENDED
                    );

            case DEACTIVATED ->
                    throw new AuthenticationDeniedException(
                            Reason.ACCOUNT_DEACTIVATED
                    );
        };
    }

    private void validateInput(
            String identifier,
            String password
    ) {

        if (identifier == null
                || identifier.isBlank()
                || identifier.length() > MAX_IDENTIFIER_LENGTH
                || password == null
                || password.isEmpty()
                || password.length() > MAX_PASSWORD_LENGTH) {

            throw new AuthenticationDeniedException(
                    Reason.INVALID_CREDENTIALS
            );
        }
    }

    private void performDummyVerification(
            String password
    ) {

        passwordEncoder.matches(
                password,
                dummyPasswordHash
        );
    }

}