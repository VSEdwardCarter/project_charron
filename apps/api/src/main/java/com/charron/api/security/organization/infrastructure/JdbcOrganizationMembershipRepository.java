package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.application.OrganizationMembershipRepository;
import com.charron.api.security.organization.domain.MembershipStatus;
import com.charron.api.security.organization.domain.OrganizationMembership;
import com.charron.api.security.organization.domain.OrganizationRole;
import org.springframework.beans.factory.annotation.Qualifier;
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
public class JdbcOrganizationMembershipRepository
        implements OrganizationMembershipRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcOrganizationMembershipRepository(
            @Qualifier("persistentJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    private static final RowMapper<OrganizationMembership>
            MEMBERSHIP_ROW_MAPPER =
            (rs, rowNum) -> new OrganizationMembership(
                    rs.getObject("id", UUID.class),
                    rs.getObject("organization_id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    OrganizationRole.valueOf(
                            rs.getString("role")
                    ),
                    MembershipStatus.valueOf(
                            rs.getString("status")
                    ),
                    rs.getObject(
                            "joined_at",
                            OffsetDateTime.class
                    ).toInstant(),
                    rs.getObject(
                            "updated_at",
                            OffsetDateTime.class
                    ).toInstant()
            );

    @Override
    public void insert(
            OrganizationMembership membership
    ) {

        Objects.requireNonNull(
                membership,
                "Organization membership is required"
        );

        jdbcTemplate.update("""
                INSERT INTO organization_memberships (
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                membership.id(),
                membership.organizationId(),
                membership.userId(),
                membership.role().name(),
                membership.status().name(),
                membership.joinedAt().atOffset(ZoneOffset.UTC),
                membership.updatedAt().atOffset(ZoneOffset.UTC)
        );
    }

    @Override
    public Optional<OrganizationMembership> findById(
            UUID membershipId
    ) {

        Objects.requireNonNull(
                membershipId,
                "Membership ID is required"
        );

        List<OrganizationMembership> results =
                jdbcTemplate.query("""
                        SELECT
                            id,
                            organization_id,
                            user_id,
                            role,
                            status,
                            joined_at,
                            updated_at
                        FROM organization_memberships
                        WHERE id = ?
                        """,
                        MEMBERSHIP_ROW_MAPPER,
                        membershipId
                );

        return results.stream().findFirst();
    }

    @Override
    public Optional<OrganizationMembership>
    findByOrganizationIdAndUserId(
            UUID organizationId,
            UUID userId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        List<OrganizationMembership> results =
                jdbcTemplate.query("""
                        SELECT
                            id,
                            organization_id,
                            user_id,
                            role,
                            status,
                            joined_at,
                            updated_at
                        FROM organization_memberships
                        WHERE organization_id = ?
                          AND user_id = ?
                        """,
                        MEMBERSHIP_ROW_MAPPER,
                        organizationId,
                        userId
                );

        return results.stream().findFirst();
    }

    @Override
    public List<OrganizationMembership> findByUserId(
            UUID userId
    ) {

        Objects.requireNonNull(
                userId,
                "User ID is required"
        );

        return jdbcTemplate.query("""
                SELECT
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                FROM organization_memberships
                WHERE user_id = ?
                ORDER BY joined_at, id
                """,
                MEMBERSHIP_ROW_MAPPER,
                userId
        );
    }

    @Override
    public List<OrganizationMembership>
    findByOrganizationId(
            UUID organizationId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        return jdbcTemplate.query("""
                SELECT
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                FROM organization_memberships
                WHERE organization_id = ?
                ORDER BY joined_at, id
                """,
                MEMBERSHIP_ROW_MAPPER,
                organizationId
        );
    }

}