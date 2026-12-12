package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.PasswordCredentialRepository;
import com.charron.api.security.authentication.domain.PasswordCredential;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPasswordCredentialRepository
        implements PasswordCredentialRepository {

    private static final RowMapper<PasswordCredential> ROW_MAPPER =
            (resultSet, rowNumber) -> new PasswordCredential(

                    resultSet.getObject(
                            "user_id",
                            UUID.class
                    ),

                    resultSet.getString(
                            "password_hash"
                    ),

                    resultSet.getObject(
                            "created_at",
                            OffsetDateTime.class
                    ).toInstant(),

                    resultSet.getObject(
                            "updated_at",
                            OffsetDateTime.class
                    ).toInstant()
            );

    private final JdbcTemplate jdbcTemplate;

    public JdbcPasswordCredentialRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    @Override
    public void insert(PasswordCredential credential) {

        Objects.requireNonNull(
                credential,
                "Password credential is required"
        );

        jdbcTemplate.update(
                """
                INSERT INTO user_password_credentials (
                    user_id,
                    password_hash,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?)
                """,

                credential.userId(),

                credential.passwordHash(),

                toOffsetDateTime(
                        credential.createdAt()
                ),

                toOffsetDateTime(
                        credential.updatedAt()
                )
        );
    }

    @Override
    public Optional<PasswordCredential> findByUserId(
            UUID userId
    ) {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        return jdbcTemplate.query(
                """
                SELECT
                    user_id,
                    password_hash,
                    created_at,
                    updated_at
                FROM user_password_credentials
                WHERE user_id = ?
                """,

                ROW_MAPPER,

                userId

        ).stream().findFirst();
    }

    @Override
    public boolean replacePasswordHash(
            UUID userId,
            String expectedPasswordHash,
            String newPasswordHash,
            Instant updatedAt
    ) {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        validatePasswordHash(expectedPasswordHash);

        validatePasswordHash(newPasswordHash);

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        int affectedRows = jdbcTemplate.update(
                """
                UPDATE user_password_credentials
                SET
                    password_hash = ?,
                    updated_at = ?
                WHERE user_id = ?
                  AND password_hash = ?
                  AND updated_at <= ?
                """,

                newPasswordHash,

                toOffsetDateTime(updatedAt),

                userId,

                expectedPasswordHash,

                toOffsetDateTime(updatedAt)
        );

        return affectedRows == 1;
    }

    private static void validatePasswordHash(
            String passwordHash
    ) {

        Objects.requireNonNull(
                passwordHash,
                "Password hash is required"
        );

        if (passwordHash.isBlank()) {
            throw new IllegalArgumentException(
                    "Password hash must not be blank"
            );
        }

        if (passwordHash.length() > 255) {
            throw new IllegalArgumentException(
                    "Password hash must not exceed 255 characters"
            );
        }

        if (!passwordHash.equals(passwordHash.strip())) {
            throw new IllegalArgumentException(
                    "Password hash must not contain surrounding whitespace"
            );
        }
    }

    private static OffsetDateTime toOffsetDateTime(
            Instant instant
    ) {

        return instant.atOffset(ZoneOffset.UTC);
    }

}