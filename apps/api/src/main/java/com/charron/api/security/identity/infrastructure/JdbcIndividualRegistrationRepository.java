package com.charron.api.security.identity.infrastructure;

import com.charron.api.security.identity.application.IndividualRegistrationRepository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcIndividualRegistrationRepository
        implements IndividualRegistrationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcIndividualRegistrationRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    @Override
    public UUID register(
            String firstName,
            String lastName,
            String email,
            String username,
            String passwordHash
    ) {

        UUID userId = jdbcTemplate.queryForObject("""
                SELECT public.register_individual_account(
                    ?, ?, ?, ?, ?
                )
                """,
                UUID.class,
                firstName,
                lastName,
                email,
                username,
                passwordHash
        );

        return Objects.requireNonNull(
                userId,
                "Registration did not return a user ID"
        );
    }
}