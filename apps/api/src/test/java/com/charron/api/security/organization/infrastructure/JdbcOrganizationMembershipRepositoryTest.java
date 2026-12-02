package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.identity.domain.User;
import com.charron.api.security.identity.domain.UserStatus;
import com.charron.api.security.identity.infrastructure.JdbcUserRepository;
import com.charron.api.security.organization.domain.MembershipStatus;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationMembership;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcOrganizationMembershipRepositoryTest {

    @Autowired
    private JdbcOrganizationMembershipRepository repository;

    @Autowired
    private JdbcUserRepository userRepository;

    @Autowired
    private JdbcOrganizationRepository organizationRepository;

    private static final Instant JOINED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            JOINED_AT.plusSeconds(60);

    @Test
    void insertsAndRetrievesMembership() {

        User user = createUser();
        Organization organization = createOrganization();

        OrganizationMembership membership =
                createMembership(
                        organization,
                        user,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        repository.insert(membership);

        OrganizationMembership restored =
                repository.findById(membership.id())
                        .orElseThrow();

        assertEquals(membership, restored);
        assertTrue(restored.isActive());
    }

    @Test
    void retrievesMembershipByOrganizationAndUser() {

        User user = createUser();
        Organization organization = createOrganization();

        OrganizationMembership membership =
                createMembership(
                        organization,
                        user,
                        OrganizationRole.ADMIN,
                        MembershipStatus.ACTIVE
                );

        repository.insert(membership);

        assertEquals(
                membership,
                repository.findByOrganizationIdAndUserId(
                        organization.id(),
                        user.id()
                ).orElseThrow()
        );
    }

    @Test
    void supportsUserMembershipInMultipleOrganizations() {

        User user = createUser();

        Organization first = createOrganization();
        Organization second = createOrganization();

        OrganizationMembership firstMembership =
                createMembership(
                        first,
                        user,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        OrganizationMembership secondMembership =
                createMembership(
                        second,
                        user,
                        OrganizationRole.VIEWER,
                        MembershipStatus.ACTIVE
                );

        repository.insert(firstMembership);
        repository.insert(secondMembership);

        List<OrganizationMembership> memberships =
                repository.findByUserId(user.id());

        assertEquals(2, memberships.size());
        assertTrue(memberships.contains(firstMembership));
        assertTrue(memberships.contains(secondMembership));
    }

    @Test
    void supportsMultipleUsersWithinOrganization() {

        Organization organization = createOrganization();

        User owner = createUser();
        User operator = createUser();

        OrganizationMembership ownerMembership =
                createMembership(
                        organization,
                        owner,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        OrganizationMembership operatorMembership =
                createMembership(
                        organization,
                        operator,
                        OrganizationRole.OPERATOR,
                        MembershipStatus.ACTIVE
                );

        repository.insert(ownerMembership);
        repository.insert(operatorMembership);

        List<OrganizationMembership> memberships =
                repository.findByOrganizationId(
                        organization.id()
                );

        assertEquals(2, memberships.size());
        assertTrue(memberships.contains(ownerMembership));
        assertTrue(memberships.contains(operatorMembership));
    }

    @Test
    void organizationLookupExcludesOtherOrganizations() {

        User user = createUser();

        Organization first = createOrganization();
        Organization second = createOrganization();

        OrganizationMembership firstMembership =
                createMembership(
                        first,
                        user,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        OrganizationMembership secondMembership =
                createMembership(
                        second,
                        user,
                        OrganizationRole.VIEWER,
                        MembershipStatus.ACTIVE
                );

        repository.insert(firstMembership);
        repository.insert(secondMembership);

        assertEquals(
                List.of(firstMembership),
                repository.findByOrganizationId(first.id())
        );

        assertEquals(
                List.of(secondMembership),
                repository.findByOrganizationId(second.id())
        );
    }

    @Test
    void userLookupExcludesOtherUsers() {

        Organization organization = createOrganization();

        User first = createUser();
        User second = createUser();

        OrganizationMembership firstMembership =
                createMembership(
                        organization,
                        first,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        OrganizationMembership secondMembership =
                createMembership(
                        organization,
                        second,
                        OrganizationRole.OPERATOR,
                        MembershipStatus.ACTIVE
                );

        repository.insert(firstMembership);
        repository.insert(secondMembership);

        assertEquals(
                List.of(firstMembership),
                repository.findByUserId(first.id())
        );

        assertEquals(
                List.of(secondMembership),
                repository.findByUserId(second.id())
        );
    }

    @Test
    void preservesSuspendedMembership() {

        User user = createUser();
        Organization organization = createOrganization();

        OrganizationMembership membership =
                createMembership(
                        organization,
                        user,
                        OrganizationRole.ADMIN,
                        MembershipStatus.SUSPENDED
                );

        repository.insert(membership);

        OrganizationMembership restored =
                repository.findByOrganizationIdAndUserId(
                        organization.id(),
                        user.id()
                ).orElseThrow();

        assertEquals(MembershipStatus.SUSPENDED, restored.status());
        assertFalse(restored.isActive());

        assertTrue(
                repository.findByUserId(user.id())
                        .contains(membership)
        );

        assertTrue(
                repository.findByOrganizationId(
                        organization.id()
                ).contains(membership)
        );
    }

    @Test
    void preservesRevokedMembership() {

        User user = createUser();
        Organization organization = createOrganization();

        OrganizationMembership membership =
                createMembership(
                        organization,
                        user,
                        OrganizationRole.OPERATOR,
                        MembershipStatus.REVOKED
                );

        repository.insert(membership);

        OrganizationMembership restored =
                repository.findById(membership.id())
                        .orElseThrow();

        assertEquals(MembershipStatus.REVOKED, restored.status());
        assertFalse(restored.isActive());

        assertTrue(
                repository.findByUserId(user.id())
                        .contains(membership)
        );

        assertTrue(
                repository.findByOrganizationId(
                        organization.id()
                ).contains(membership)
        );
    }

    @Test
    void supportsAllOrganizationRoles() {

        Organization organization = createOrganization();

        for (OrganizationRole role : OrganizationRole.values()) {

            User user = createUser();

            OrganizationMembership membership =
                    createMembership(
                            organization,
                            user,
                            role,
                            MembershipStatus.ACTIVE
                    );

            repository.insert(membership);

            assertEquals(
                    role,
                    repository.findById(membership.id())
                            .orElseThrow()
                            .role()
            );
        }
    }

    @Test
    void returnsEmptyForUnknownMembershipId() {

        assertTrue(
                repository.findById(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyForUnknownOrganizationUserAssociation() {

        assertTrue(
                repository.findByOrganizationIdAndUserId(
                        UUID.randomUUID(),
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyWhenUserBelongsToDifferentOrganization() {

        User user = createUser();

        Organization first = createOrganization();
        Organization second = createOrganization();

        repository.insert(
                createMembership(
                        first,
                        user,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                )
        );

        assertTrue(
                repository.findByOrganizationIdAndUserId(
                        second.id(),
                        user.id()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyListForUnknownUser() {

        assertTrue(
                repository.findByUserId(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyListForUnknownOrganization() {

        assertTrue(
                repository.findByOrganizationId(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void rejectsDuplicateMembershipId() {

        Organization organization = createOrganization();

        User first = createUser();
        User second = createUser();

        OrganizationMembership membership =
                createMembership(
                        organization,
                        first,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        repository.insert(membership);

        OrganizationMembership duplicate =
                new OrganizationMembership(
                        membership.id(),
                        organization.id(),
                        second.id(),
                        OrganizationRole.OPERATOR,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        UPDATED_AT
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsDuplicateOrganizationUserAssociation() {

        User user = createUser();
        Organization organization = createOrganization();

        OrganizationMembership first =
                createMembership(
                        organization,
                        user,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );

        OrganizationMembership duplicate =
                createMembership(
                        organization,
                        user,
                        OrganizationRole.ADMIN,
                        MembershipStatus.ACTIVE
                );

        repository.insert(first);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsMembershipForUnknownUser() {

        Organization organization = createOrganization();

        OrganizationMembership membership =
                new OrganizationMembership(
                        UUID.randomUUID(),
                        organization.id(),
                        UUID.randomUUID(),
                        OrganizationRole.OPERATOR,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        UPDATED_AT
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(membership)
        );
    }

    @Test
    void rejectsMembershipForUnknownOrganization() {

        User user = createUser();

        OrganizationMembership membership =
                new OrganizationMembership(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        user.id(),
                        OrganizationRole.OPERATOR,
                        MembershipStatus.ACTIVE,
                        JOINED_AT,
                        UPDATED_AT
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(membership)
        );
    }

    @Test
    void rejectsNullMembershipInsertion() {

        assertThrows(
                NullPointerException.class,
                () -> repository.insert(null)
        );
    }

    @Test
    void rejectsNullMembershipIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findById(null)
        );
    }

    @Test
    void rejectsNullOrganizationIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByOrganizationId(null)
        );
    }

    @Test
    void rejectsNullUserIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByUserId(null)
        );
    }

    @Test
    void rejectsNullOrganizationIdInAssociationLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByOrganizationIdAndUserId(
                        null,
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void rejectsNullUserIdInAssociationLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByOrganizationIdAndUserId(
                        UUID.randomUUID(),
                        null
                )
        );
    }

    private User createUser() {

        UUID id = UUID.randomUUID();

        User user = new User(
                id,
                id + "@example.com",
                "Membership Test User",
                UserStatus.ACTIVE,
                JOINED_AT,
                UPDATED_AT
        );

        userRepository.insert(user);

        return user;
    }

    private Organization createOrganization() {

        Organization organization = new Organization(
                UUID.randomUUID(),
                "Membership Test Logistics",
                OrganizationStatus.ACTIVE,
                JOINED_AT,
                UPDATED_AT
        );

        organizationRepository.insert(organization);

        return organization;
    }

    private OrganizationMembership createMembership(
            Organization organization,
            User user,
            OrganizationRole role,
            MembershipStatus status
    ) {

        return new OrganizationMembership(
                UUID.randomUUID(),
                organization.id(),
                user.id(),
                role,
                status,
                JOINED_AT,
                UPDATED_AT
        );
    }
}