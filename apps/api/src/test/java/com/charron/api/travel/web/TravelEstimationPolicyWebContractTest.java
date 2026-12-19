package com.charron.api.travel.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import com.charron.api.travel.application.TravelEstimationPolicyService;

import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;
import com.charron.api.travel.domain.SystemGeographicTravelTimeDefaults;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelEstimationPolicyWebContractTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID SESSION =
            UUID.randomUUID();

    private static final String CONFIGURATION = """
            {
                "expectedPolicyRevision": 0,
                "parameters": {
                    "minimumEffectiveSpeedMetersPerSecond": 10.0,
                    "maximumEffectiveSpeedMetersPerSecond": 20.0,
                    "minimumRoadDistanceMultiplier": 1.1,
                    "maximumRoadDistanceMultiplier": 1.6
                }
            }
            """;

    private final JsonMapper mapper =
            JsonMapper.builder().build();

    private TravelEstimationPolicyService service;

    private OperationalAuthorizationService authorizationService;

    private CharronPrincipal principal;

    private TravelEstimationPolicyController controller;

    @BeforeEach
    void setUp() {

        service =
                mock(TravelEstimationPolicyService.class);

        authorizationService =
                mock(OperationalAuthorizationService.class);

        principal =
                mock(CharronPrincipal.class);

        controller = new TravelEstimationPolicyController(

                service,

                authorizationService
        );
    }

    // ========================================================
    // Configured and effective response contracts
    // ========================================================

    @Test
    void returnsEffectiveSystemDefaultsForUnconfiguredPolicy() {

        var response =
                TravelEstimationPolicyResponse.from(

                        TravelEstimationPolicySnapshot
                                .unconfigured(ORGANIZATION)
                );

        assertEquals(
                0L,
                response.policyRevision()
        );

        assertFalse(response.persisted());

        assertFalse(response.configured());

        assertNull(response.parameters());

        assertEquals(

                15.6464,

                response.effectiveParameters()
                        .minimumEffectiveSpeedMetersPerSecond(),

                1.0e-9
        );

        assertEquals(

                24.5872,

                response.effectiveParameters()
                        .maximumEffectiveSpeedMetersPerSecond(),

                1.0e-9
        );

        assertEquals(

                1.15,

                response.effectiveParameters()
                        .minimumRoadDistanceMultiplier()
        );

        assertEquals(

                1.45,

                response.effectiveParameters()
                        .maximumRoadDistanceMultiplier()
        );

        assertEquals(

                TravelEstimationPolicySnapshot
                        .ResolutionLevel.SYSTEM_DEFAULT,

                response.resolutionLevel()
        );

        assertEquals(

                SystemGeographicTravelTimeDefaults
                        .BASIS_REFERENCE,

                response.basisReference()
        );
    }

    @Test
    void returnsConfiguredOrganizationParameters() {

        var snapshot =
                new TravelEstimationPolicySnapshot(

                        configuredPolicy(),

                        4L
                );

        var response =
                TravelEstimationPolicyResponse.from(snapshot);

        assertTrue(response.persisted());

        assertTrue(response.configured());

        assertEquals(4L, response.policyRevision());

        assertEquals(

                response.parameters(),

                response.effectiveParameters()
        );

        assertEquals(

                TravelEstimationPolicySnapshot
                        .ResolutionLevel.ORGANIZATION_DEFAULT,

                response.resolutionLevel()
        );

        assertEquals(

                "travel-estimation-policy:"
                        + ORGANIZATION
                        + ":revision:4",

                response.basisReference()
        );
    }

    @Test
    void serializesEffectiveParametersInResponse() {

        var response =
                TravelEstimationPolicyResponse.from(

                        TravelEstimationPolicySnapshot
                                .unconfigured(ORGANIZATION)
                );

        JsonNode body = mapper.readTree(

                mapper.writeValueAsString(response)
        );

        assertTrue(

                body.path("policyRevision")
                        .isIntegralNumber()
        );

        assertEquals(

                "SYSTEM_DEFAULT",

                body.path("resolutionLevel").asText()
        );

        assertTrue(

                body.path("effectiveParameters")

                        .path("minimumEffectiveSpeedMetersPerSecond")

                        .isNumber()
        );

        assertTrue(

                body.path("effectiveParameters")

                        .path("maximumRoadDistanceMultiplier")

                        .isNumber()
        );
    }

    // ========================================================
    // Request validation
    // ========================================================

    @Test
    void acceptsCompleteConfiguration() {

        var request =
                TravelEstimationPolicyRequest.from(
                        json(CONFIGURATION)
                );

        assertEquals(
                0L,
                request.expectedPolicyRevision()
        );

        assertEquals(

                configuredPolicy(),

                request.toPolicy(ORGANIZATION)
        );
    }

    @Test
    void acceptsExplicitConfigurationClearing() {

        var request =
                TravelEstimationPolicyRequest.from(
                        json("""
                                {
                                    "expectedPolicyRevision": 3,
                                    "parameters": null
                                }
                                """)
                );

        assertEquals(
                3L,
                request.expectedPolicyRevision()
        );

        assertFalse(

                request.toPolicy(ORGANIZATION)
                        .isConfigured()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {

            "{}",

            """
            {
                "expectedPolicyRevision": 0
            }
            """,

            """
            {
                "parameters": null
            }
            """,

            """
            {
                "expectedPolicyRevision": -1,
                "parameters": null
            }
            """,

            """
            {
                "expectedPolicyRevision": 0.5,
                "parameters": null
            }
            """,

            """
            {
                "expectedPolicyRevision": "1",
                "parameters": null
            }
            """,

            """
            {
                "expectedPolicyRevision": 9223372036854775808,
                "parameters": null
            }
            """,

            """
            {
                "expectedPolicyRevision": 0,
                "parameters": {}
            }
            """,

            """
            {
                "expectedPolicyRevision": 0,
                "parameters": []
            }
            """,

            """
            {
                "expectedPolicyRevision": 0,
                "parameters": {
                    "minimumEffectiveSpeedMetersPerSecond": 10.0
                }
            }
            """,

            """
            {
                "expectedPolicyRevision": 0,
                "parameters": {
                    "minimumEffectiveSpeedMetersPerSecond": "10",
                    "maximumEffectiveSpeedMetersPerSecond": 20,
                    "minimumRoadDistanceMultiplier": 1.1,
                    "maximumRoadDistanceMultiplier": 1.6
                }
            }
            """,

            """
            {
                "expectedPolicyRevision": 0,
                "parameters": {
                    "minimumEffectiveSpeedMetersPerSecond": 30,
                    "maximumEffectiveSpeedMetersPerSecond": 20,
                    "minimumRoadDistanceMultiplier": 1.1,
                    "maximumRoadDistanceMultiplier": 1.6
                }
            }
            """
    })
    void rejectsInvalidRequests(String body) {

        assertThrows(

                IllegalArgumentException.class,

                () -> TravelEstimationPolicyRequest.from(
                        json(body)
                )
        );
    }

    // ========================================================
    // Authorization
    // ========================================================

    @Test
    void organizationRetrievalRequiresReadPermission() {

        authorizeOrganization(
                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        when(service.get(ORGANIZATION))

                .thenReturn(

                        TravelEstimationPolicySnapshot
                                .unconfigured(ORGANIZATION)
                );

        var response = controller.get(

                ORGANIZATION,

                null,

                principal
        );

        assertFalse(response.configured());

        verify(authorizationService).requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA
        );

        verify(service).get(ORGANIZATION);
    }

    @Test
    void organizationConfigurationRequiresManagementPermission() {

        authorizeOrganization(
                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY
        );

        var policy = configuredPolicy();

        when(service.save(
                ORGANIZATION,
                policy,
                0L
        )).thenReturn(

                new TravelEstimationPolicySnapshot(
                        policy,
                        1L
                )
        );

        var response = controller.save(

                ORGANIZATION,

                null,

                principal,

                json(CONFIGURATION)
        );

        assertTrue(response.configured());

        assertEquals(
                1L,
                response.policyRevision()
        );

        verify(authorizationService).requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY
        );

        verify(service).save(
                ORGANIZATION,
                policy,
                0L
        );
    }

    @Test
    void sandboxRetrievalUsesAuthorizedOrganization() {

        when(authorizationService.requirePermission(

                principal,

                null,

                SESSION,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        when(service.get(ORGANIZATION))

                .thenReturn(

                        TravelEstimationPolicySnapshot
                                .unconfigured(ORGANIZATION)
                );

        var response =
                controller.get(
                        null,
                        SESSION,
                        principal
                );

        assertFalse(response.configured());

        verify(service).get(ORGANIZATION);
    }

    @Test
    void sandboxConfigurationUsesAuthorizedOrganization() {

        when(authorizationService.requirePermission(

                principal,

                null,

                SESSION,

                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY

        )).thenReturn(ORGANIZATION);

        var policy = configuredPolicy();

        when(service.save(
                ORGANIZATION,
                policy,
                0L
        )).thenReturn(

                new TravelEstimationPolicySnapshot(
                        policy,
                        1L
                )
        );

        var response = controller.save(

                null,

                SESSION,

                principal,

                json(CONFIGURATION)
        );

        assertTrue(response.configured());

        verify(service).save(
                ORGANIZATION,
                policy,
                0L
        );
    }

    @Test
    void deniedConfigurationDoesNotReachService() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY

        )).thenThrow(

                new AccessDeniedException(
                        "Access denied"
                )
        );

        assertThrows(

                AccessDeniedException.class,

                () -> controller.save(

                        ORGANIZATION,

                        null,

                        principal,

                        json(CONFIGURATION)
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void deniedRetrievalDoesNotReachService() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenThrow(

                new AccessDeniedException(
                        "Access denied"
                )
        );

        assertThrows(

                AccessDeniedException.class,

                () -> controller.get(

                        ORGANIZATION,

                        null,

                        principal
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void authorizedInvalidRequestDoesNotReachService() {

        authorizeOrganization(

                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> controller.save(

                        ORGANIZATION,

                        null,

                        principal,

                        json("{}")
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Standardized error responses
    // ========================================================

    @Test
    void invalidConfigurationProducesBadRequest() {

        var handler =
                new TravelEstimationPolicyExceptionHandler();

        var problem = handler.handleInvalidConfiguration(

                new IllegalArgumentException(
                        "Invalid parameters"
                )
        );

        assertEquals(

                HttpStatus.BAD_REQUEST.value(),

                problem.getStatus()
        );

        assertEquals(

                "INVALID_TRAVEL_ESTIMATION_POLICY",

                problem.getProperties().get("code")
        );
    }

    @Test
    void revisionConflictRequiresRefresh() {

        var handler =
                new TravelEstimationPolicyExceptionHandler();

        var problem =
                handler.handleRevisionConflict();

        assertEquals(

                HttpStatus.CONFLICT.value(),

                problem.getStatus()
        );

        assertEquals(

                "TRAVEL_ESTIMATION_POLICY_REVISION_CHANGED",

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
    void controllerPropagatesRevisionConflict() {

        authorizeOrganization(

                OrganizationPermission.MANAGE_TRAVEL_ESTIMATION_POLICY
        );

        when(service.save(

                ORGANIZATION,

                configuredPolicy(),

                0L

        )).thenThrow(

                new OptimisticLockingFailureException(
                        "Revision changed"
                )
        );

        assertThrows(

                OptimisticLockingFailureException.class,

                () -> controller.save(

                        ORGANIZATION,

                        null,

                        principal,

                        json(CONFIGURATION)
                )
        );
    }

    // ========================================================
    // Test helpers
    // ========================================================

    private void authorizeOrganization(

            OrganizationPermission permission

    ) {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                permission

        )).thenReturn(ORGANIZATION);
    }

    private JsonNode json(String value) {

        return mapper.readTree(value);
    }

    private static TravelEstimationPolicy configuredPolicy() {

        return new TravelEstimationPolicy(

                ORGANIZATION,

                Optional.of(

                        new TravelEstimationPolicy.Parameters(

                                10.0,

                                20.0,

                                1.1,

                                1.6
                        )
                )
        );
    }
}