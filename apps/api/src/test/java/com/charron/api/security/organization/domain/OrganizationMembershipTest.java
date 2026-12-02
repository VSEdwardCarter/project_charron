package com.charron.api.security.organization.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrganizationMembershipTest {

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final Instant JOINED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            JOINED_AT.plusSeconds(60);

    @Test
    void createsValidMembership() {

        OrganizationMembership membership =
                createMembership(
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        assertEquals(MEMBERSHIP_ID, membership.id());
        assertEquals(ORGANIZATION_ID, membership.organizationId());
        assertEquals(USER_ID, membership.userId());
        assertEquals(OrganizationRole.OWNER, membership.role());
        assertEquals(MembershipStatus.ACTIVE, membership.status());
        assertEquals(JOINED_AT, membership.joinedAt());
        assertEquals(UPDATED_AT, membership.updatedAt());
        assertTrue(membership.isActive());
    }

    @Test
    void supportsAllOrganizationRoles() {

        for (OrganizationRole role : OrganizationRole.values()) {

            OrganizationMembership membership =
                    createMembership(
                            role,
                            MembershipStatus.ACTIVE
                    );

            assertEquals(role, membership.role());
        }
    }

    @Test
    void rejectsMissingMembershipId() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationMembership(
                        null,
                        ORGANIZATION_ID,
                        USER_ID,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingOrganizationId() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationMembership(
                        MEMBERSHIP_ID,
                        null,
                        USER_ID,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationMembership(
                        MEMBERSHIP_ID,
                        ORGANIZATION_ID,
                        null,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingRole() {

        assertThrows(
                NullPointerException.class,
                () -> createMembership(
                        null,
                        MembershipStatus.ACTIVE
                )
        );
    }

    @Test
    void rejectsMissingStatus() {

        assertThrows(
                NullPointerException.class,
                () -> createMembership(
                        OrganizationRole.OWNER,
                        null
                )
        );
    }

    @Test
    void rejectsMissingJoinedTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationMembership(
                        MEMBERSHIP_ID,
                        ORGANIZATION_ID,
                        USER_ID,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        null,
                        UPDATED_AT
                )
        );
    }

    @Test
    void rejectsMissingUpdateTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new OrganizationMembership(
                        MEMBERSHIP_ID,
                        ORGANIZATION_ID,
                        USER_ID,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        null
                )
        );
    }

    @Test
    void rejectsUpdateBeforeJoining() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new OrganizationMembership(
                        MEMBERSHIP_ID,
                        ORGANIZATION_ID,
                        USER_ID,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        JOINED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void permitsEqualJoinedAndUpdateTimestamps() {

        assertDoesNotThrow(
                () -> new OrganizationMembership(
                        MEMBERSHIP_ID,
                        ORGANIZATION_ID,
                        USER_ID,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        JOINED_AT
                )
        );
    }

    @Test
    void suspendedMembershipIsNotActive() {

        assertFalse(
                createMembership(
                        OrganizationRole.OWNER,
                        MembershipStatus.SUSPENDED
                ).isActive()
        );
    }

    @Test
    void revokedMembershipIsNotActive() {

        assertFalse(
                createMembership(
                        OrganizationRole.OWNER,
                        MembershipStatus.REVOKED
                ).isActive()
        );
    }

    private OrganizationMembership createMembership(
            OrganizationRole role,
            MembershipStatus status
    ) {

        return new OrganizationMembership(
                MEMBERSHIP_ID,
                ORGANIZATION_ID,
                USER_ID,
                role,
                status,
                JOINED_AT,
                UPDATED_AT
        );
    }
}