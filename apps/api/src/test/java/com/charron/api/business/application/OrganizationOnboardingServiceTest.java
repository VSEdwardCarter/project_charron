package com.charron.api.business.application;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
import com.charron.api.security.organization.domain.OrganizationRegistration;
import com.charron.api.security.organization.domain.OrganizationStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;

import org.springframework.security.access.AccessDeniedException;

import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrganizationOnboardingServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    private static final UUID PERSISTED_ID = UUID.randomUUID();

    private static final Instant NOW = Instant.now();

    private OrganizationOnboardingService service;

    private OrganizationAuthorizationService authorizationService;

    private UUID capturedUserId;

    private Organization capturedOrganization;

    private OrganizationProfile capturedProfile;

    private List<OrganizationRegistration> capturedRegistrations;

    private int repositoryCalls;

    @BeforeEach
    void setUp() {

        authorizationService =
                mock(OrganizationAuthorizationService.class);

        OrganizationOnboardingRepository repository =
                (userId, organization, profile, registrations) -> {

                    repositoryCalls++;

                    capturedUserId = userId;
                    capturedOrganization = organization;
                    capturedProfile = profile;
                    capturedRegistrations = registrations;

                    return PERSISTED_ID;
                };

        service = new OrganizationOnboardingService(
                repository,
                authorizationService
        );
    }

    @Test
    void createsOrganizationForAuthenticatedUser() {

        Organization organization = organization(
                OrganizationStatus.ACTIVE
        );

        OrganizationProfile profile = profile(ORGANIZATION_ID);

        OrganizationRegistration registration = registration(
                ORGANIZATION_ID,
                "SELF_REPORTED"
        );

        UUID result = service.create(
                principal(),
                organization,
                profile,
                List.of(registration)
        );

        assertEquals(PERSISTED_ID, result);
        assertEquals(USER_ID, capturedUserId);
        assertEquals(organization, capturedOrganization);
        assertEquals(profile, capturedProfile);
        assertEquals(
                List.of(registration),
                capturedRegistrations
        );

        assertEquals(1, repositoryCalls);
    }

    @Test
    void createsOrganizationWithoutRegistrations() {

        UUID result = service.create(
                principal(),
                organization(OrganizationStatus.ACTIVE),
                profile(ORGANIZATION_ID),
                List.of()
        );

        assertEquals(PERSISTED_ID, result);
        assertTrue(capturedRegistrations.isEmpty());
        assertEquals(1, repositoryCalls);
    }

    @Test
    void treatsNullRegistrationsAsEmpty() {

        service.create(
                principal(),
                organization(OrganizationStatus.ACTIVE),
                profile(ORGANIZATION_ID),
                null
        );

        assertTrue(capturedRegistrations.isEmpty());
        assertEquals(1, repositoryCalls);
    }

    @Test
    void rejectsUnauthenticatedUser() {

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                () -> service.create(
                        null,
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of()
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void rejectsPrincipalWithoutUserId() {

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                () -> service.create(
                        () -> null,
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of()
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void rejectsInactiveOrganization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        principal(),
                        organization(OrganizationStatus.SUSPENDED),
                        profile(ORGANIZATION_ID),
                        List.of()
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void rejectsProfileForDifferentOrganization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        principal(),
                        organization(OrganizationStatus.ACTIVE),
                        profile(UUID.randomUUID()),
                        List.of()
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void rejectsRegistrationForDifferentOrganization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        principal(),
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of(
                                registration(
                                        UUID.randomUUID(),
                                        "SELF_REPORTED"
                                )
                        )
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void rejectsUnsupportedRegistrationSource() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        principal(),
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of(
                                registration(
                                        ORGANIZATION_ID,
                                        "VERIFIED"
                                )
                        )
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void rejectsDuplicateRegistrations() {

        OrganizationRegistration first = registration(
                ORGANIZATION_ID,
                "SELF_REPORTED"
        );

        OrganizationRegistration second = registration(
                ORGANIZATION_ID,
                "SELF_REPORTED"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        principal(),
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of(first, second)
                )
        );

        assertEquals(0, repositoryCalls);
    }

    @Test
    void deniesOrganizationCreationWithoutAuthorization() {

        CharronPrincipal principal = principal();

        doThrow(
                new AccessDeniedException(
                        "Organization creation authorization required"
                )
        ).when(authorizationService)
                .requireOrganizationCreationPermission(principal);

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        principal,
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of()
                )
        );

        assertEquals(0, repositoryCalls);

        verify(authorizationService)
                .requireOrganizationCreationPermission(principal);
    }

    @Test
    void checksAuthorizationBeforeOrganizationCreation() {

        CharronPrincipal principal = principal();

        doAnswer(invocation -> {

            assertEquals(0, repositoryCalls);

            return null;

        }).when(authorizationService)
                .requireOrganizationCreationPermission(principal);

        UUID result = service.create(
                principal,
                organization(OrganizationStatus.ACTIVE),
                profile(ORGANIZATION_ID),
                List.of()
        );

        assertEquals(PERSISTED_ID, result);

        assertEquals(1, repositoryCalls);

        verify(authorizationService)
                .requireOrganizationCreationPermission(principal);
    }

    @Test
    void doesNotEvaluateAuthorizationWithoutAuthentication() {

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                () -> service.create(
                        null,
                        organization(OrganizationStatus.ACTIVE),
                        profile(ORGANIZATION_ID),
                        List.of()
                )
        );

        verifyNoInteractions(authorizationService);

        assertEquals(0, repositoryCalls);
    }

    private CharronPrincipal principal() {

        return () -> USER_ID;
    }

    private Organization organization(
            OrganizationStatus status
    ) {

        return new Organization(
                ORGANIZATION_ID,
                "Test Logistics",
                status,
                NOW,
                NOW
        );
    }

    private OrganizationProfile profile(
            UUID organizationId
    ) {

        return new OrganizationProfile(
                organizationId,
                "Test Logistics LLC",
                null,
                "LLC",
                "US",
                null,
                null,
                "Denver",
                "CO",
                null,
                null,
                null,
                null,
                NOW,
                NOW
        );
    }

    private OrganizationRegistration registration(
            UUID organizationId,
            String source
    ) {

        return new OrganizationRegistration(
                UUID.randomUUID(),
                organizationId,
                "USDOT",
                "123456",
                source,
                NOW,
                NOW
        );
    }
}