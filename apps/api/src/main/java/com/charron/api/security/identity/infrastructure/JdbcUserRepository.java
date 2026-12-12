package com.charron.api.security.identity.infrastructure;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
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
public class JdbcUserRepository implements UserRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final String USER_COLUMNS = """
            id,
            email,
            display_name,
            status,
            created_at,
            updated_at,
            username,
            first_name,
            last_name,
            email_verified_at
            """;

    public JdbcUserRepository(@Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<User> USER_ROW_MAPPER =
            (rs, rowNum) -> {

                OffsetDateTime emailVerifiedAt =
                        rs.getObject(
                                "email_verified_at",
                                OffsetDateTime.class
                        );

                return new User(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("display_name"),
                        UserStatus.valueOf(
                                rs.getString("status")
                        ),
                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class
                        ).toInstant(),
                        rs.getObject(
                                "updated_at",
                                OffsetDateTime.class
                        ).toInstant(),
                        rs.getString("username"),
                        rs.getString("first_name"),
                        rs.getString("last_name"),
                        emailVerifiedAt == null
                                ? null
                                : emailVerifiedAt.toInstant()
                );
            };

    @Override
    public void insert(User user) {

        Objects.requireNonNull(
                user,
                "User is required"
        );

        jdbcTemplate.update("""
                INSERT INTO public.users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at,
                    username,
                    first_name,
                    last_name,
                    email_verified_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                user.id(),
                user.email(),
                user.displayName(),
                user.status().name(),
                toOffsetDateTime(user.createdAt()),
                toOffsetDateTime(user.updatedAt()),
                user.username(),
                user.firstName(),
                user.lastName(),
                toOffsetDateTime(user.emailVerifiedAt())
        );
    }

    @Override
    public Optional<User> findById(UUID userId) {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        return jdbcTemplate.query(
                "SELECT " + USER_COLUMNS +
                        " FROM public.users WHERE id = ?",
                USER_ROW_MAPPER,
                userId
        ).stream().findFirst();
    }

    @Override
    public Optional<User> findByEmail(String email) {

        Objects.requireNonNull(
                email,
                "Email is required"
        );

        if (email.isBlank()) {

            throw new IllegalArgumentException(
                    "Email must not be blank"
            );
        }

        return jdbcTemplate.query(
                "SELECT " + USER_COLUMNS +
                        " FROM public.users WHERE lower(email) = lower(?)",
                USER_ROW_MAPPER,
                email.strip()
        ).stream().findFirst();
    }

    @Override
    public Optional<User> findByUsername(String username) {

        Objects.requireNonNull(
                username,
                "Username is required"
        );

        if (username.isBlank()) {

            throw new IllegalArgumentException(
                    "Username must not be blank"
            );
        }

        return jdbcTemplate.query(
                "SELECT " + USER_COLUMNS +
                        " FROM public.users " +
                        "WHERE lower(username) = lower(?) " +
                        "AND username IS NOT NULL",
                USER_ROW_MAPPER,
                username.strip()
        ).stream().findFirst();
    }

    private static OffsetDateTime toOffsetDateTime(
            Instant instant
    ) {

        return instant == null
                ? null
                : instant.atOffset(ZoneOffset.UTC);
    }
}