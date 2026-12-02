package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.ExternalIdentity;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import org.springframework.stereotype.Service;

import java.util.Objects;

import static com.charron.api.security.authentication.application
        .AuthenticationDeniedException.Reason;

@Service
public class ExternalIdentityResolutionService {

    private final ExternalIdentityRepository externalIdentityRepository;

    private final UserRepository userRepository;

    public ExternalIdentityResolutionService(
            ExternalIdentityRepository externalIdentityRepository,
            UserRepository userRepository
    ) {

        this.externalIdentityRepository = Objects.requireNonNull(
                externalIdentityRepository,
                "External identity repository is required"
        );

        this.userRepository = Objects.requireNonNull(
                userRepository,
                "User repository is required"
        );
    }

    public User resolve(String issuer, String subject) {

        ExternalIdentity externalIdentity =
                externalIdentityRepository
                        .findByIssuerAndSubject(issuer, subject)
                        .orElseThrow(() ->
                                new AuthenticationDeniedException(
                                        Reason.EXTERNAL_IDENTITY_NOT_LINKED
                                )
                        );

        User user = userRepository
                .findById(externalIdentity.userId())
                .orElseThrow(() ->
                        new AuthenticationDeniedException(
                                Reason.USER_NOT_FOUND
                        )
                );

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

}