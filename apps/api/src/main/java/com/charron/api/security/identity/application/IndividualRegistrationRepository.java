package com.charron.api.security.identity.application;

import java.util.UUID;

public interface IndividualRegistrationRepository {

    UUID register(
            String firstName,
            String lastName,
            String email,
            String username,
            String passwordHash
    );
}