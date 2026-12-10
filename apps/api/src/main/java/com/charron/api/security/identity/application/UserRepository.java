package com.charron.api.security.identity.application;

import com.charron.api.security.identity.domain.User;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository {

    void insert(User user);

    Optional<User> findById(UUID userId);

    Optional<User> findByEmail(String email);

    Optional<User> findByUsername(String username);
}