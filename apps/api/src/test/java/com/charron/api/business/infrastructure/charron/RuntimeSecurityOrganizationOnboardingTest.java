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
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import com.charron.api.support.OrganizationTestFixture;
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
import org.springframework.test.context.transaction.AfterTransaction;
import org.junit.jupiter.api.AfterEach;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;
import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.sql.SQLException;
import java.util.ArrayList;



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

    @Autowired
    private OrganizationAuthorizationService authorizationService;

    private JdbcTemplate adminJdbcTemplate;

    private final List<UUID> authorizationFixtures =
            new ArrayList<>();

    private final List<UUID> userFixtures =
            new ArrayList<>();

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

        DriverManagerDataSource adminDataSource =
                new DriverManagerDataSource();

        adminDataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/charron_test"
        );

        adminDataSource.setUsername("charron_test");
        adminDataSource.setPassword("charron_test_only");

        adminJdbcTemplate = new JdbcTemplate(adminDataSource);

        assertEquals(
                "charron_test",
                adminJdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                adminJdbcTemplate.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        createActiveUserFixture();
        createActiveUserFixture();
    }

    private void createActiveUserFixture() {

        UUID userId = UUID.randomUUID();

        userFixtures.add(userId);

        adminJdbcTemplate.update("""
                INSERT INTO public.users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, 'Organization Onboarding Test',
                        'ACTIVE',
                        CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP)
                """,
                userId,
                userId + "@example.test"
        );
    }

    @AfterTransaction
    void cleanUpTransactionalFixtures() {

        deleteFixtures();
    }

    @AfterEach
    void cleanUpNonTransactionalFixtures() {

        if (!org.springframework.test.context.transaction
                .TestTransaction.isActive()) {

            deleteFixtures();
        }
    }

    private void deleteFixtures() {

        if (adminJdbcTemplate == null) {
            return;
        }

        deleteAuthorizationFixtures();

        for (UUID userId : userFixtures) {

            OrganizationTestFixture.deleteUserFixture(
                    adminJdbcTemplate,
                    userId
            );
        }

        userFixtures.clear();
    }

    private void deleteAuthorizationFixtures() {

        if (adminJdbcTemplate == null) {
            return;
        }

        for (UUID authorizationId : authorizationFixtures) {

            adminJdbcTemplate.update("""
                DELETE FROM
                    public.organization_creation_authorizations
                WHERE id = ?
                """,
                    authorizationId
            );
        }

        authorizationFixtures.clear();
    }

    @Test
    void createsOrganizationWithOwnerMembership() {

        UUID userId = activeUserId();
        issueAuthorization(userId);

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

        issueAuthorization(userId);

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

        issueAuthorization(userId);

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

        issueAuthorization(userId);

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

        issueAuthorization(userId);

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

        List<UUID> users = List.copyOf(userFixtures);

        assertEquals(
                2,
                users.size(),
                "Two active test users are required"
        );

        UUID firstUser = users.get(0);
        UUID secondUser = users.get(1);

        issueAuthorization(firstUser);
        issueAuthorization(secondUser);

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

        issueAuthorization(userId);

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
        assertTrue(
                authorizationService.canCreateOrganization(userId),
                "Failed provisioning must not consume authorization"
        );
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

        assertEquals(2, userFixtures.size());

        return userFixtures.getFirst();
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

    private UUID issueAuthorization(UUID userId) {

        UUID authorizationId = UUID.randomUUID();

        adminJdbcTemplate.update("""
            INSERT INTO public.organization_creation_authorizations (
                id,
                user_id,
                issued_by,
                issued_at,
                expires_at
            )
            VALUES (
                ?, ?, ?,
                clock_timestamp(),
                clock_timestamp() + INTERVAL '7 days'
            )
            """,
                authorizationId,
                userId,
                userId
        );

        authorizationFixtures.add(authorizationId);

        return authorizationId;
    }

    @Test
    void deniesOrganizationCreationWithoutAuthorization() {

        UUID userId = activeUserId();

        Organization organization = organization();

        assertFalse(
                authorizationService.canCreateOrganization(userId)
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        () -> userId,
                        organization,
                        profile(organization.id()),
                        List.of()
                )
        );

        assertOrganizationDoesNotExist(
                organization.name()
        );
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void databaseDeniesOrganizationCreationWithoutAuthorization() {

        UUID userId = activeUserId();

        Organization organization = organization();

        assertSqlState(
                "42501",
                () -> onboardingRepository.create(
                        userId,
                        organization,
                        profile(organization.id()),
                        List.of()
                )
        );

        assertOrganizationDoesNotExist(
                organization.name()
        );
    }

    @Test
    void consumesAuthorizationAfterSuccessfulCreation() {

        UUID userId = activeUserId();

        UUID authorizationId =
                issueAuthorization(userId);

        assertTrue(
                authorizationService.canCreateOrganization(userId)
        );

        Organization organization = organization();

        UUID organizationId = service.create(
                () -> userId,
                organization,
                profile(organization.id()),
                List.of()
        );

        assertNotNull(organizationId);

        assertFalse(
                authorizationService.canCreateOrganization(userId)
        );

        assertNotNull(
                organizationRepository
                        .findById(organizationId)
                        .orElseThrow()
        );

        assertNotNull(authorizationId);
    }

    @Test
    void deniesReuseOfConsumedAuthorization() {

        UUID userId = activeUserId();

        issueAuthorization(userId);

        Organization first = organization();

        service.create(
                () -> userId,
                first,
                profile(first.id()),
                List.of()
        );

        Organization second = organization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        () -> userId,
                        second,
                        profile(second.id()),
                        List.of()
                )
        );

        assertOrganizationDoesNotExist(
                second.name()
        );
    }

    @Test
    void rejectsExpiredAuthorization() {

        UUID userId = activeUserId();

        UUID authorizationId =
                issueAuthorization(userId);

        adminJdbcTemplate.update("""
            UPDATE public.organization_creation_authorizations
            SET issued_at =
                    clock_timestamp() - INTERVAL '8 days',
                expires_at =
                    clock_timestamp() - INTERVAL '1 day'
            WHERE id = ?
            """,
                authorizationId
        );

        assertFalse(
                authorizationService.canCreateOrganization(userId)
        );

        Organization organization = organization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        () -> userId,
                        organization,
                        profile(organization.id()),
                        List.of()
                )
        );
    }

    @Test
    void rejectsRevokedAuthorization() {

        UUID userId = activeUserId();

        UUID authorizationId =
                issueAuthorization(userId);

        adminJdbcTemplate.update("""
            UPDATE public.organization_creation_authorizations
            SET revoked_at = clock_timestamp()
            WHERE id = ?
            """,
                authorizationId
        );

        assertFalse(
                authorizationService.canCreateOrganization(userId)
        );

        Organization organization = organization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        () -> userId,
                        organization,
                        profile(organization.id()),
                        List.of()
                )
        );
    }

    @Test
    void authorizationCannotBeUsedByAnotherIndividual() {

        List<UUID> users = List.copyOf(userFixtures);

        assertEquals(2, users.size());

        UUID authorizedUser = users.get(0);

        UUID unauthorizedUser = users.get(1);

        issueAuthorization(authorizedUser);

        assertTrue(
                authorizationService.canCreateOrganization(
                        authorizedUser
                )
        );

        assertFalse(
                authorizationService.canCreateOrganization(
                        unauthorizedUser
                )
        );

        Organization organization = organization();

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        () -> unauthorizedUser,
                        organization,
                        profile(organization.id()),
                        List.of()
                )
        );
    }

    private void assertSqlState(
            String expectedState,
            Runnable operation
    ) {

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                operation::run
        );

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(
                        expectedState,
                        sqlException.getSQLState()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected underlying SQLException", exception);
    }
}