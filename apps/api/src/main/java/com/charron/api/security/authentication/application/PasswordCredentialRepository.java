package com.charron.api.security.authentication.application;

import com.charron.api.security.authentication.domain.PasswordCredential;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordCredentialRepository {

    void insert(PasswordCredential credential);

    Optional<PasswordCredential> findByUserId(UUID userId);

    boolean replacePasswordHash(
            UUID userId,
            String expectedPasswordHash,
            String newPasswordHash,
            Instant updatedAt
    );

}