package com.charron.api.shipment.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.shipment.application.GeographicCompatibilityPolicyService;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;

import java.util.OptionalDouble;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeographicCompatibilityPolicyControllerTest {

    private static final UUID ORGANIZATION_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID MEMBERSHIP_ID =
            UUID.randomUUID();

    private GeographicCompatibilityPolicyService service;

    private CharronPrincipal principal;

    private GeographicCompatibilityPolicyController controller;

    @BeforeEach
    void setUp() {

        service = mock(
                GeographicCompatibilityPolicyService.class
        );

        principal = mock(CharronPrincipal.class);

        when(principal.getUserId())
                .thenReturn(USER_ID);

        controller =
                new GeographicCompatibilityPolicyController(
                        service,
                        new OperationalAuthorizationService()
                );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @ParameterizedTest
    @EnumSource(OrganizationRole.class)
    void everyOrganizationRoleCanRetrievePolicy(
            OrganizationRole role
    ) {

        establishContext(role);

        GeographicCompatibilityPolicySnapshot snapshot =
                GeographicCompatibilityPolicySnapshot.unconfigured(
                        ORGANIZATION_ID
                );

        when(service.get(ORGANIZATION_ID))
                .thenReturn(snapshot);

        GeographicCompatibilityPolicyResponse response =
                controller.get(
                        ORGANIZATION_ID,
                        null,
                        principal
                );

        assertEquals(0L, response.policyRevision());

        assertFalse(response.persisted());

        assertFalse(response.configured());

        assertNull(
                response.maximumAdditionalDistanceMeters()
        );

        verify(service).get(ORGANIZATION_ID);
    }

    @ParameterizedTest
    @EnumSource(
            value = OrganizationRole.class,
            names = {"OWNER", "ADMIN"}
    )
    void authorizedRolesCanSavePolicy(
            OrganizationRole role
    ) {

        establishContext(role);

        GeographicCompatibilityPolicyRequest request =
                configuredRequest(0L);

        GeographicCompatibilityPolicy policy =
                request.toPolicy(ORGANIZATION_ID);

        GeographicCompatibilityPolicySnapshot snapshot =
                new GeographicCompatibilityPolicySnapshot(
                        policy,
                        1L
                );

        when(service.save(
                ORGANIZATION_ID,
                policy,
                0L
        )).thenReturn(snapshot);

        GeographicCompatibilityPolicyResponse response =
                controller.save(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        request
                );

        assertEquals(1L, response.policyRevision());

        assertTrue(response.persisted());

        assertTrue(response.configured());

        assertEquals(
                5000.0,
                response.maximumAdditionalDistanceMeters()
        );

        assertEquals(
                0.15,
                response.maximumRelativeDistanceIncreaseFraction()
        );

        assertNull(
                response.minimumConsolidationDistanceReductionMeters()
        );

        assertEquals(
                0.0,
                response.maximumEmptyTransferDistanceMeters()
        );

        verify(service).save(
                ORGANIZATION_ID,
                policy,
                0L
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = OrganizationRole.class,
            names = {"OPERATOR", "VIEWER"}
    )
    void unauthorizedRolesCannotModifyPolicy(
            OrganizationRole role
    ) {

        establishContext(role);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.save(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        configuredRequest(0L)
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsCrossOrganizationRead() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.get(
                        UUID.randomUUID(),
                        null,
                        principal
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsCrossOrganizationSave() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.save(
                        UUID.randomUUID(),
                        null,
                        principal,
                        configuredRequest(0L)
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingAuthentication() {

        establishContext(OrganizationRole.OWNER);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.get(
                        ORGANIZATION_ID,
                        null,
                        null
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingExpectedRevision() {

        establishContext(OrganizationRole.OWNER);

        GeographicCompatibilityPolicyRequest request =
                new GeographicCompatibilityPolicyRequest(
                        null,
                        5000.0,
                        null,
                        null,
                        null
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.save(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        request
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void rejectsNegativeCriterion() {

        establishContext(OrganizationRole.OWNER);

        GeographicCompatibilityPolicyRequest request =
                new GeographicCompatibilityPolicyRequest(
                        0L,
                        -5000.0,
                        null,
                        null,
                        null
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.save(
                        ORGANIZATION_ID,
                        null,
                        principal,
                        request
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void preservesConfiguredZeroAndUnconfiguredCriteria() {

        GeographicCompatibilityPolicyRequest request =
                new GeographicCompatibilityPolicyRequest(
                        0L,
                        0.0,
                        null,
                        null,
                        null
                );

        GeographicCompatibilityPolicy policy =
                request.toPolicy(ORGANIZATION_ID);

        assertEquals(
                OptionalDouble.of(0.0),
                policy.maximumAdditionalDistanceMeters()
        );

        assertTrue(
                policy.maximumRelativeDistanceIncreaseFraction()
                        .isEmpty()
        );
    }

    @Test
    void returnsConflictProblemForStaleRevision() {

        GeographicCompatibilityPolicyExceptionHandler handler =
                new GeographicCompatibilityPolicyExceptionHandler();

        ProblemDetail problem =
                handler.handleRevisionConflict();

        assertEquals(409, problem.getStatus());

        assertEquals(
                "GEOGRAPHIC_COMPATIBILITY_POLICY_REVISION_CHANGED",
                problem.getProperties().get("code")
        );

        assertEquals(
                Boolean.TRUE,
                problem.getProperties().get("refreshRequired")
        );

        assertEquals(
                Boolean.FALSE,
                problem.getProperties().get("retryable")
        );
    }

    @Test
    void returnsBadRequestProblemForInvalidPolicy() {

        GeographicCompatibilityPolicyExceptionHandler handler =
                new GeographicCompatibilityPolicyExceptionHandler();

        ProblemDetail problem =
                handler.handleInvalidRequest(
                        new IllegalArgumentException(
                                "Invalid configured criterion"
                        )
                );

        assertEquals(400, problem.getStatus());

        assertEquals(
                "INVALID_GEOGRAPHIC_COMPATIBILITY_POLICY",
                problem.getProperties().get("code")
        );
    }

    private void establishContext(
            OrganizationRole role
    ) {

        TenantContextHolder.establish(
                new TenantContext(
                        USER_ID,
                        ORGANIZATION_ID,
                        MEMBERSHIP_ID,
                        role,
                        OrganizationAuthorizationService
                                .permissionsForRole(role)
                )
        );
    }

    private GeographicCompatibilityPolicyRequest configuredRequest(
            long expectedRevision
    ) {

        return new GeographicCompatibilityPolicyRequest(
                expectedRevision,
                5000.0,
                0.15,
                null,
                0.0
        );
    }
}