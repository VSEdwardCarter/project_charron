package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.application.ExternalIdentityRepository;
import com.charron.api.security.authentication.domain.ExternalIdentity;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcExternalIdentityRepository
        implements ExternalIdentityRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcExternalIdentityRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<ExternalIdentity>
            EXTERNAL_IDENTITY_ROW_MAPPER =
            (rs, rowNum) -> {

                OffsetDateTime lastAuthenticatedAt =
                        rs.getObject(
                                "last_authenticated_at",
                                OffsetDateTime.class
                        );

                return new ExternalIdentity(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("issuer"),
                        rs.getString("subject"),
                        rs.getObject(
                                "created_at",
                                OffsetDateTime.class
                        ).toInstant(),
                        lastAuthenticatedAt == null
                                ? null
                                : lastAuthenticatedAt.toInstant()
                );
            };

    @Override
    public void insert(ExternalIdentity externalIdentity) {

        Objects.requireNonNull(
                externalIdentity,
                "External identity is required"
        );

        OffsetDateTime lastAuthenticatedAt =
                externalIdentity.lastAuthenticatedAt() == null
                        ? null
                        : externalIdentity.lastAuthenticatedAt()
                        .atOffset(ZoneOffset.UTC);

        jdbcTemplate.update("""
                INSERT INTO user_external_identities (
                    id,
                    user_id,
                    issuer,
                    subject,
                    created_at,
                    last_authenticated_at
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                externalIdentity.id(),
                externalIdentity.userId(),
                externalIdentity.issuer(),
                externalIdentity.subject(),
                externalIdentity.createdAt()
                        .atOffset(ZoneOffset.UTC),
                lastAuthenticatedAt
        );
    }

    @Override
    public Optional<ExternalIdentity> findById(
            UUID externalIdentityId
    ) {

        Objects.requireNonNull(
                externalIdentityId,
                "External identity ID is required"
        );

        List<ExternalIdentity> results =
                jdbcTemplate.query("""
                        SELECT
                            id,
                            user_id,
                            issuer,
                            subject,
                            created_at,
                            last_authenticated_at
                        FROM user_external_identities
                        WHERE id = ?
                        """,
                        EXTERNAL_IDENTITY_ROW_MAPPER,
                        externalIdentityId
                );

        return results.stream().findFirst();
    }

    @Override
    public Optional<ExternalIdentity> findByIssuerAndSubject(
            String issuer,
            String subject
    ) {

        Objects.requireNonNull(
                issuer,
                "Identity issuer is required"
        );

        Objects.requireNonNull(
                subject,
                "Identity subject is required"
        );

        if (issuer.isBlank()
                || !issuer.equals(issuer.strip())
                || issuer.length() > 512) {

            throw new IllegalArgumentException(
                    "Invalid identity issuer"
            );
        }

        if (subject.isBlank()
                || !subject.equals(subject.strip())
                || subject.length() > 255) {

            throw new IllegalArgumentException(
                    "Invalid identity subject"
            );
        }

        List<ExternalIdentity> results =
                jdbcTemplate.query("""
                        SELECT
                            id,
                            user_id,
                            issuer,
                            subject,
                            created_at,
                            last_authenticated_at
                        FROM user_external_identities
                        WHERE issuer = ?
                          AND subject = ?
                        """,
                        EXTERNAL_IDENTITY_ROW_MAPPER,
                        issuer,
                        subject
                );

        return results.stream().findFirst();
    }

    @Override
    public List<ExternalIdentity> findByUserId(
            UUID userId
    ) {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        return jdbcTemplate.query("""
                SELECT
                    id,
                    user_id,
                    issuer,
                    subject,
                    created_at,
                    last_authenticated_at
                FROM user_external_identities
                WHERE user_id = ?
                ORDER BY created_at, id
                """,
                EXTERNAL_IDENTITY_ROW_MAPPER,
                userId
        );
    }

    @Override
    public boolean recordSuccessfulAuthentication(
            UUID externalIdentityId,
            Instant authenticatedAt
    ) {

        Objects.requireNonNull(
                externalIdentityId,
                "External identity ID is required"
        );

        Objects.requireNonNull(
                authenticatedAt,
                "Authentication timestamp is required"
        );

        OffsetDateTime timestamp =
                authenticatedAt.atOffset(ZoneOffset.UTC);

        int updatedRows = jdbcTemplate.update("""
                UPDATE user_external_identities
                SET last_authenticated_at = ?
                WHERE id = ?
                  AND created_at <= ?
                  AND (
                      last_authenticated_at IS NULL
                      OR last_authenticated_at <= ?
                  )
                """,
                timestamp,
                externalIdentityId,
                timestamp,
                timestamp
        );

        return updatedRows == 1;
    }

}