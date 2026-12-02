package com.charron.api.security.identity.infrastructure;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcUserRepository implements UserRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcUserRepository(JdbcTemplate jdbcTemplate) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<User> USER_ROW_MAPPER =
            (rs, rowNum) -> new User(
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
                    ).toInstant()
            );

    @Override
    public void insert(User user) {

        Objects.requireNonNull(
                user,
                "User is required"
        );

        jdbcTemplate.update("""
                INSERT INTO users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                user.id(),
                user.email(),
                user.displayName(),
                user.status().name(),
                user.createdAt().atOffset(ZoneOffset.UTC),
                user.updatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    @Override
    public Optional<User> findById(UUID userId) {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        List<User> results = jdbcTemplate.query("""
                SELECT
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                FROM users
                WHERE id = ?
                """,
                USER_ROW_MAPPER,
                userId
        );

        return results.stream().findFirst();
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

        List<User> results = jdbcTemplate.query("""
                SELECT
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                FROM users
                WHERE lower(email) = lower(?)
                """,
                USER_ROW_MAPPER,
                email.strip()
        );

        return results.stream().findFirst();
    }

}