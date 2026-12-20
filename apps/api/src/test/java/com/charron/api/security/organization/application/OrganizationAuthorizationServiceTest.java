package com.charron.api.security.organization.application;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationMembership;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.tenant.domain.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.access.AccessDeniedException;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrganizationAuthorizationServiceTest {

    @org.junit.jupiter.api.Test
    void handlingProfileManagementRequiresAdministrativeAuthority() {

        var permission =
                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES;

        org.junit.jupiter.api.Assertions.assertTrue(

                OrganizationAuthorizationService.permissionsForRole(
                        OrganizationRole.OWNER
                ).contains(permission)
        );

        org.junit.jupiter.api.Assertions.assertTrue(

                OrganizationAuthorizationService.permissionsForRole(
                        OrganizationRole.ADMIN
                ).contains(permission)
        );

        org.junit.jupiter.api.Assertions.assertFalse(

                OrganizationAuthorizationService.permissionsForRole(
                        OrganizationRole.OPERATOR
                ).contains(permission)
        );

        org.junit.jupiter.api.Assertions.assertFalse(

                OrganizationAuthorizationService.permissionsForRole(
                        OrganizationRole.VIEWER
                ).contains(permission)
        );
    }


    private OrganizationCreationAuthorizationRepository
            creationAuthorizationRepository;

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private UserRepository userRepository;

    private OrganizationRepository organizationRepository;

    private OrganizationMembershipRepository membershipRepository;

    private OrganizationAuthorizationService service;

    @BeforeEach
    void setUp() {

        userRepository = mock(UserRepository.class);

        organizationRepository =
                mock(OrganizationRepository.class);

        membershipRepository =
                mock(OrganizationMembershipRepository.class);

        creationAuthorizationRepository =
                mock(OrganizationCreationAuthorizationRepository.class);

        service = new OrganizationAuthorizationService(
                userRepository,
                organizationRepository,
                membershipRepository,
                creationAuthorizationRepository
        );
    }

    private OrganizationMembership configureActiveMembership(
            OrganizationRole role
    ) {

        configureActiveUser();
        configureActiveOrganization();

        OrganizationMembership membership =
                mock(OrganizationMembership.class);

        when(membership.id())
                .thenReturn(UUID.randomUUID());

        when(membership.userId())
                .thenReturn(USER_ID);

        when(membership.organizationId())
                .thenReturn(ORGANIZATION_ID);

        when(membership.role())
                .thenReturn(role);

        when(membership.isActive())
                .thenReturn(true);

        when(membershipRepository
                .findByOrganizationIdAndUserId(
                        ORGANIZATION_ID,
                        USER_ID
                ))
                .thenReturn(Optional.of(membership));

        return membership;
    }

    @Test
    void deniesMissingUserIdentifier() {

        assertFalse(service.isAllowed(
                null,
                ORGANIZATION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        ));

        verifyNoInteractions(
                userRepository,
                organizationRepository,
                membershipRepository
        );
    }

    @Test
    void deniesMissingOrganizationIdentifier() {

        assertFalse(service.isAllowed(
                USER_ID,
                null,
                OrganizationPermission.READ_OPERATIONAL_DATA
        ));
    }

    @Test
    void deniesMissingPermission() {

        assertFalse(service.isAllowed(
                USER_ID,
                ORGANIZATION_ID,
                null
        ));
    }

    @Test
    void deniesUnknownUser() {

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.empty());

        assertFalse(canRead());

        verifyNoInteractions(
                organizationRepository,
                membershipRepository
        );
    }

    @Test
    void deniesInactiveUser() {

        User user = mock(User.class);

        when(user.isActive()).thenReturn(false);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        assertFalse(canRead());

        verifyNoInteractions(
                organizationRepository,
                membershipRepository
        );
    }

    @Test
    void deniesUnknownOrganization() {

        configureActiveUser();

        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        assertFalse(canRead());

        verifyNoInteractions(membershipRepository);
    }

    @Test
    void deniesInactiveOrganization() {

        configureActiveUser();

        Organization organization =
                mock(Organization.class);

        when(organization.isActive()).thenReturn(false);

        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(organization));

        assertFalse(canRead());

        verifyNoInteractions(membershipRepository);
    }

    @Test
    void deniesUserWithoutOrganizationMembership() {

        configureActiveUser();

        configureActiveOrganization();

        when(membershipRepository
                .findByOrganizationIdAndUserId(
                        ORGANIZATION_ID,
                        USER_ID
                ))
                .thenReturn(Optional.empty());

        assertFalse(canRead());
    }

    @Test
    void deniesInactiveMembership() {

        configureActiveUser();

        configureActiveOrganization();

        OrganizationMembership membership =
                mock(OrganizationMembership.class);

        when(membership.isActive()).thenReturn(false);

        when(membershipRepository
                .findByOrganizationIdAndUserId(
                        ORGANIZATION_ID,
                        USER_ID
                ))
                .thenReturn(Optional.of(membership));

        assertFalse(canRead());
    }

    @Test
    void throwsAccessDeniedExceptionWhenPermissionRequired() {

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                AccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID,
                        ORGANIZATION_ID,
                        OrganizationPermission.MANAGE_EQUIPMENT
                )
        );
    }

    private boolean canRead() {

        return service.isAllowed(
                USER_ID,
                ORGANIZATION_ID,
                OrganizationPermission.READ_OPERATIONAL_DATA
        );
    }

    private void configureActiveUser() {

        User user = mock(User.class);

        when(user.isActive()).thenReturn(true);

        when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));
    }

    private void configureActiveOrganization() {

        Organization organization =
                mock(Organization.class);

        when(organization.isActive()).thenReturn(true);

        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(organization));
    }

    @ParameterizedTest(name = "{0} | {1} | allowed={2}")
    @MethodSource("rolePermissionCases")
    void enforcesRolePermissionMatrix(
            OrganizationRole role,
            OrganizationPermission permission,
            boolean expected
    ) {

        configureActiveUser();

        configureActiveOrganization();

        OrganizationMembership membership =
                mock(OrganizationMembership.class);

        when(membership.isActive())
                .thenReturn(true);

        when(membership.role())
                .thenReturn(role);

        when(membership.organizationId())
                .thenReturn(ORGANIZATION_ID);

        when(membership.userId())
                .thenReturn(USER_ID);

        when(membershipRepository
                .findByOrganizationIdAndUserId(
                        ORGANIZATION_ID,
                        USER_ID
                ))
                .thenReturn(Optional.of(membership));

        assertEquals(
                expected,
                service.isAllowed(
                        USER_ID,
                        ORGANIZATION_ID,
                        permission
                )
        );
    }

    private static Stream<Arguments> rolePermissionCases() {

        Set<OrganizationPermission> ownerPermissions = Set.of(
                OrganizationPermission.READ_OPERATIONAL_DATA,
                OrganizationPermission.MANAGE_EQUIPMENT,
                OrganizationPermission.MANAGE_CARGO,
                OrganizationPermission.MANAGE_SHIPMENTS,
                OrganizationPermission.MANAGE_LOCATIONS,
                OrganizationPermission.MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY,
                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES,
                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY,
                OrganizationPermission.READ_COMMERCIAL_DATA,
                OrganizationPermission.MANAGE_COMMERCIAL_DATA,
                OrganizationPermission.MANAGE_MOVEMENTS,
                OrganizationPermission.MANAGE_LOADING_PLANS,
                OrganizationPermission.ISSUE_MANIFESTS,
                OrganizationPermission.DELETE_OPERATIONAL_DATA,
                OrganizationPermission.MANAGE_MEMBERS,
                OrganizationPermission.MANAGE_ORGANIZATION,
                OrganizationPermission.TRANSFER_OWNERSHIP,
                OrganizationPermission.DEACTIVATE_ORGANIZATION
        );

        Set<OrganizationPermission> adminPermissions = Set.of(
                OrganizationPermission.READ_OPERATIONAL_DATA,
                OrganizationPermission.MANAGE_EQUIPMENT,
                OrganizationPermission.MANAGE_CARGO,
                OrganizationPermission.MANAGE_SHIPMENTS,
                OrganizationPermission.MANAGE_LOCATIONS,
                OrganizationPermission.MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY,
                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES,
                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY,
                OrganizationPermission.READ_COMMERCIAL_DATA,
                OrganizationPermission.MANAGE_COMMERCIAL_DATA,
                OrganizationPermission.MANAGE_MOVEMENTS,
                OrganizationPermission.MANAGE_LOADING_PLANS,
                OrganizationPermission.ISSUE_MANIFESTS,
                OrganizationPermission.DELETE_OPERATIONAL_DATA,
                OrganizationPermission.MANAGE_MEMBERS,
                OrganizationPermission.MANAGE_ORGANIZATION
        );

        Set<OrganizationPermission> operatorPermissions = Set.of(
                OrganizationPermission.READ_OPERATIONAL_DATA,
                OrganizationPermission.MANAGE_EQUIPMENT,
                OrganizationPermission.MANAGE_CARGO,
                OrganizationPermission.MANAGE_SHIPMENTS,
                OrganizationPermission.MANAGE_LOCATIONS,
                OrganizationPermission.MANAGE_MOVEMENTS,
                OrganizationPermission.MANAGE_LOADING_PLANS,
                OrganizationPermission.ISSUE_MANIFESTS
        );

        Set<OrganizationPermission> viewerPermissions = Set.of(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        return Arrays.stream(OrganizationRole.values())
                .flatMap(role -> {

                    Set<OrganizationPermission> permitted =
                            switch (role) {

                                case OWNER -> ownerPermissions;

                                case ADMIN -> adminPermissions;

                                case OPERATOR -> operatorPermissions;

                                case VIEWER -> viewerPermissions;
                            };

                    return Arrays.stream(
                                    OrganizationPermission.values()
                            )
                            .map(permission -> Arguments.of(
                                    role,
                                    permission,
                                    permitted.contains(permission)
                            ));
                });
    }

    @Test
    void resolvesAuthorizedTenantContext() {

        OrganizationMembership membership =
                configureActiveMembership(
                        OrganizationRole.OWNER
                );

        CharronPrincipal principal = () -> USER_ID;

        TenantContext context = service.requireTenantContext(
                principal,
                ORGANIZATION_ID
        );

        assertAll(
                () -> assertEquals(
                        USER_ID,
                        context.userId()
                ),
                () -> assertEquals(
                        ORGANIZATION_ID,
                        context.organizationId()
                ),
                () -> assertEquals(
                        membership.id(),
                        context.membershipId()
                ),
                () -> assertEquals(
                        OrganizationRole.OWNER,
                        context.role()
                ),
                () -> assertEquals(
                        Set.of(OrganizationPermission.values()),
                        context.permissions()
                )
        );
    }

    @Test
    void tenantContextPermissionsAreImmutable() {

        configureActiveMembership(OrganizationRole.VIEWER);

        TenantContext context = service.requireTenantContext(
                () -> USER_ID,
                ORGANIZATION_ID
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> context.permissions().add(
                        OrganizationPermission.MANAGE_EQUIPMENT
                )
        );
    }

    @Test
    void deniesTenantContextWithoutPrincipal() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireTenantContext(
                        null,
                        ORGANIZATION_ID
                )
        );
    }

    @Test
    void deniesTenantContextWithoutOrganization() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireTenantContext(
                        () -> USER_ID,
                        null
                )
        );
    }

    @Test
    void deniesTenantContextWithoutMembership() {

        configureActiveUser();
        configureActiveOrganization();

        when(membershipRepository
                .findByOrganizationIdAndUserId(
                        ORGANIZATION_ID,
                        USER_ID
                ))
                .thenReturn(Optional.empty());

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireTenantContext(
                        () -> USER_ID,
                        ORGANIZATION_ID
                )
        );
    }

    @Test
    void deniesTenantContextWithInactiveMembership() {

        OrganizationMembership membership =
                configureActiveMembership(
                        OrganizationRole.OWNER
                );

        when(membership.isActive())
                .thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireTenantContext(
                        () -> USER_ID,
                        ORGANIZATION_ID
                )
        );
    }

    @Test
    void deniesTenantContextWithMismatchedOrganization() {

        OrganizationMembership membership =
                configureActiveMembership(
                        OrganizationRole.OWNER
                );

        when(membership.organizationId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireTenantContext(
                        () -> USER_ID,
                        ORGANIZATION_ID
                )
        );
    }

    @Test
    void deniesTenantContextWithMismatchedUser() {

        OrganizationMembership membership =
                configureActiveMembership(
                        OrganizationRole.OWNER
                );

        when(membership.userId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireTenantContext(
                        () -> USER_ID,
                        ORGANIZATION_ID
                )
        );
    }

    @ParameterizedTest
    @MethodSource("rolePermissionCases")
    void tenantContextEnforcesExistingPermissionMatrix(
            OrganizationRole role,
            OrganizationPermission permission,
            boolean expected
    ) {

        configureActiveMembership(role);

        TenantContext context = service.requireTenantContext(
                () -> USER_ID,
                ORGANIZATION_ID
        );

        assertEquals(
                expected,
                context.hasPermission(permission)
        );
    }

    @Test
    void permitsAuthorizedOrganizationCreation() {

        when(creationAuthorizationRepository
                .canCreateOrganization(USER_ID))
                .thenReturn(true);

        assertTrue(
                service.canCreateOrganization(USER_ID)
        );

        assertDoesNotThrow(
                () -> service.requireOrganizationCreationPermission(
                        () -> USER_ID
                )
        );
    }

    @Test
    void deniesOrganizationCreationWithoutAuthorization() {

        when(creationAuthorizationRepository
                .canCreateOrganization(USER_ID))
                .thenReturn(false);

        assertFalse(
                service.canCreateOrganization(USER_ID)
        );

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireOrganizationCreationPermission(
                        () -> USER_ID
                )
        );
    }

    @Test
    void deniesOrganizationCreationWithoutUserIdentifier() {

        assertFalse(
                service.canCreateOrganization(null)
        );

        verifyNoInteractions(
                creationAuthorizationRepository
        );
    }

    @Test
    void deniesOrganizationCreationWithoutPrincipal() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.requireOrganizationCreationPermission(null)
        );

        verifyNoInteractions(
                creationAuthorizationRepository
        );
    }

    @Test
    void existingOwnershipDoesNotGrantOrganizationCreation() {

        configureActiveMembership(
                OrganizationRole.OWNER
        );

        assertTrue(canRead());

        assertFalse(
                service.canCreateOrganization(USER_ID)
        );
    }

    @Test
    void organizationCreationDoesNotRequireExistingMembership() {

        when(creationAuthorizationRepository
                .canCreateOrganization(USER_ID))
                .thenReturn(true);

        assertTrue(
                service.canCreateOrganization(USER_ID)
        );

        verifyNoInteractions(
                organizationRepository,
                membershipRepository
        );
    }
}