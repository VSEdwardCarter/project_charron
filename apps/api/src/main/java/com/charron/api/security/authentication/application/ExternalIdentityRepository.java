package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.ExternalIdentity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExternalIdentityRepository {

    void insert(ExternalIdentity externalIdentity);

    Optional<ExternalIdentity> findById(UUID externalIdentityId);

    Optional<ExternalIdentity> findByIssuerAndSubject(
            String issuer,
            String subject
    );

    List<ExternalIdentity> findByUserId(UUID userId);

    boolean recordSuccessfulAuthentication(
            UUID externalIdentityId,
            Instant authenticatedAt
    );

}