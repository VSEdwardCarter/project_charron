package com.charron.api.business.infrastructure.charron;

import com.charron.api.business.application.OrganizationOnboardingRepository;
import com.charron.api.business.application.OrganizationOnboardingService;
import com.charron.api.security.organization.application.OrganizationRepository;
import com.charron.api.security.organization.application.OrganizationMembershipRepository;
import com.charron.api.security.organization.application.OrganizationProfileRepository;
import com.charron.api.security.organization.application.OrganizationRegistrationRepository;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
import com.charron.api.security.organization.domain.OrganizationRegistration;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({"test", "restricted-runtime", "security-test"})
@Transactional
class RuntimeSecurityOrganizationOnboardingTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OrganizationOnboardingService service;

    @Autowired
    private OrganizationOnboardingRepository onboardingRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationMembershipRepository membershipRepository;

    @Autowired
    private OrganizationProfileRepository profileRepository;

    @Autowired
    private OrganizationRegistrationRepository registrationRepository;

    @BeforeEach
    void verifyTestEnvironment() {

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test_runtime",
                jdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );
    }

    @Test
    void createsOrganizationWithOwnerMembership() {

        UUID userId = activeUserId();

        Organization organization = organization();

        UUID organizationId = service.create(
                () -> userId,
                organization,
                profile(organization.id()),
                List.of()
        );

        Organization restored = organizationRepository
                .findById(organizationId)
                .orElseThrow();

        assertEquals(organizationId, restored.id());
        assertEquals(organization.name(), restored.name());
        assertTrue(restored.isActive());

        var membership = membershipRepository
                .findByOrganizationIdAndUserId(
                        organizationId,
                        userId
                )
                .orElseThrow();

        assertEquals(OrganizationRole.OWNER, membership.role());
        assertTrue(membership.isActive());

        assertEquals(
                1,
                membershipRepository
                        .findByOrganizationId(organizationId)
                        .size()
        );
    }

    @Test
    void persistsCompleteBusinessProfile() {

        UUID userId = activeUserId();

        Organization organization = organization();

        OrganizationProfile expected = profile(organization.id());

        UUID organizationId = service.create(
                () -> userId,
                organization,
                expected,
                List.of()
        );

        OrganizationProfile restored = profileRepository
                .findByOrganizationId(organizationId)
                .orElseThrow();

        assertEquals(organizationId, restored.organizationId());
        assertEquals(expected.legalName(), restored.legalName());
        assertEquals(expected.dbaName(), restored.dbaName());
        assertEquals(expected.businessStructure(), restored.businessStructure());
        assertEquals(expected.countryCode(), restored.countryCode());
        assertEquals(expected.streetAddress(), restored.streetAddress());
        assertEquals(expected.streetAddressLine2(), restored.streetAddressLine2());
        assertEquals(expected.city(), restored.city());
        assertEquals(expected.stateProvince(), restored.stateProvince());
        assertEquals(expected.postalCode(), restored.postalCode());
        assertEquals(expected.businessPhone(), restored.businessPhone());
        assertEquals(expected.businessEmail(), restored.businessEmail());
        assertEquals(expected.website(), restored.website());

        assertNotNull(restored.createdAt());
        assertEquals(restored.createdAt(), restored.updatedAt());
    }

    @Test
    void createsOrganizationWithoutExternalRegistrations() {

        UUID userId = activeUserId();

        Organization organization = organization();

        UUID organizationId = service.create(
                () -> userId,
                organization,
                profile(organization.id()),
                List.of()
        );

        assertTrue(
                organizationRepository
                        .findById(organizationId)
                        .isPresent()
        );

        assertTrue(
                registrationRepository
                        .findByOrganizationId(organizationId)
                        .isEmpty()
        );
    }

    @Test
    void persistsSelfReportedRegistrations() {

        UUID userId = activeUserId();

        Organization organization = organization();

        UUID organizationId = service.create(
                () -> userId,
                organization,
                profile(organization.id()),
                List.of(
                        registration(
                                organization.id(),
                                "USDOT",
                                "123456"
                        ),
                        registration(
                                organization.id(),
                                "MC",
                                "654321"
                        )
                )
        );

        List<OrganizationRegistration> registrations =
                registrationRepository.findByOrganizationId(
                        organizationId
                );

        assertEquals(2, registrations.size());

        assertTrue(
                registrations.stream().allMatch(
                        registration ->
                                organizationId.equals(
                                        registration.organizationId()
                                )
                )
        );

        assertTrue(
                registrations.stream().allMatch(
                        registration ->
                                "SELF_REPORTED".equals(
                                        registration.source()
                                )
                )
        );

        assertTrue(
                registrations.stream().anyMatch(
                        registration ->
                                "USDOT".equals(
                                        registration.registrationType()
                                )
                                        && "123456".equals(
                                        registration.registrationValue()
                                )
                )
        );

        assertTrue(
                registrations.stream().anyMatch(
                        registration ->
                                "MC".equals(
                                        registration.registrationType()
                                )
                                        && "654321".equals(
                                        registration.registrationValue()
                                )
                )
        );
    }

    @Test
    void databaseEnforcesRegistrationSource() {

        UUID userId = activeUserId();

        Organization organization = organization();

        Instant now = Instant.now();

        OrganizationRegistration registration =
                new OrganizationRegistration(
                        UUID.randomUUID(),
                        organization.id(),
                        "USDOT",
                        "123456",
                        "VERIFIED",
                        now,
                        now
                );

        UUID organizationId = onboardingRepository.create(
                userId,
                organization,
                profile(organization.id()),
                List.of(registration)
        );

        List<OrganizationRegistration> restored =
                registrationRepository.findByOrganizationId(
                        organizationId
                );

        assertEquals(1, restored.size());

        assertEquals(
                "SELF_REPORTED",
                restored.getFirst().source()
        );
    }

    @Test
    void existingRegistrationDoesNotGrantMembership() {

        List<UUID> users = jdbcTemplate.queryForList(
                """
                SELECT id
                FROM public.users
                WHERE status = 'ACTIVE'
                ORDER BY id
                LIMIT 2
                """,
                UUID.class
        );

        assertEquals(
                2,
                users.size(),
                "Two active test users are required"
        );

        UUID firstUser = users.get(0);
        UUID secondUser = users.get(1);

        Organization first = organization();
        Organization second = organization();

        UUID firstId = service.create(
                () -> firstUser,
                first,
                profile(first.id()),
                List.of(
                        registration(
                                first.id(),
                                "USDOT",
                                "123456"
                        )
                )
        );

        UUID secondId = service.create(
                () -> secondUser,
                second,
                profile(second.id()),
                List.of(
                        registration(
                                second.id(),
                                "USDOT",
                                "123456"
                        )
                )
        );

        assertNotEquals(firstId, secondId);

        assertTrue(
                membershipRepository
                        .findByOrganizationIdAndUserId(
                                firstId,
                                secondUser
                        )
                        .isEmpty()
        );

        assertTrue(
                membershipRepository
                        .findByOrganizationIdAndUserId(
                                secondId,
                                firstUser
                        )
                        .isEmpty()
        );

        assertEquals(
                1,
                membershipRepository
                        .findByOrganizationId(firstId)
                        .size()
        );

        assertEquals(
                1,
                membershipRepository
                        .findByOrganizationId(secondId)
                        .size()
        );
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsUnknownUser() {

        Organization organization = organization();

        assertThrows(
                DataAccessException.class,
                () -> onboardingRepository.create(
                        UUID.randomUUID(),
                        organization,
                        profile(organization.id()),
                        List.of()
                )
        );

        assertOrganizationDoesNotExist(organization.name());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedProvisioningDoesNotLeavePartialRecords() {

        UUID userId = activeUserId();

        Organization organization = organization();

        OrganizationProfile profile = profile(organization.id());

        OrganizationRegistration first = registration(
                organization.id(),
                "USDOT",
                "123456"
        );

        OrganizationRegistration duplicate = registration(
                organization.id(),
                "USDOT",
                "123456"
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> onboardingRepository.create(
                        userId,
                        organization,
                        profile,
                        List.of(first, duplicate)
                )
        );

        assertOrganizationDoesNotExist(organization.name());

        Long profiles = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.organization_profiles
                WHERE legal_name = ?
                """,
                Long.class,
                profile.legalName()
        );

        assertEquals(0L, profiles);
    }

    private void assertOrganizationDoesNotExist(String name) {

        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.organizations
                WHERE name = ?
                """,
                Long.class,
                name
        );

        assertEquals(0L, count);
    }

    private UUID activeUserId() {

        List<UUID> users = jdbcTemplate.queryForList(
                """
                SELECT id
                FROM public.users
                WHERE status = 'ACTIVE'
                ORDER BY id
                LIMIT 1
                """,
                UUID.class
        );

        assertFalse(
                users.isEmpty(),
                "An active test user is required"
        );

        return users.getFirst();
    }

    private Organization organization() {

        Instant now = Instant.now();

        return new Organization(
                UUID.randomUUID(),
                "Onboarding Test " + UUID.randomUUID(),
                OrganizationStatus.ACTIVE,
                now,
                now
        );
    }

    private OrganizationProfile profile(UUID organizationId) {

        Instant now = Instant.now();

        String name = jdbcIndependentProfileName(organizationId);

        return new OrganizationProfile(
                organizationId,
                name,
                "Example Transportation",
                "LLC",
                "US",
                "100 Example Street",
                "Suite 200",
                "Denver",
                "CO",
                "80202",
                "3035550100",
                "logistics@example.com",
                "https://example.com",
                now,
                now
        );
    }

    private String jdbcIndependentProfileName(UUID organizationId) {

        return "Onboarding Profile " + organizationId;
    }

    private OrganizationRegistration registration(
            UUID organizationId,
            String type,
            String value
    ) {

        Instant now = Instant.now();

        return new OrganizationRegistration(
                UUID.randomUUID(),
                organizationId,
                type,
                value,
                "SELF_REPORTED",
                now,
                now
        );
    }
}