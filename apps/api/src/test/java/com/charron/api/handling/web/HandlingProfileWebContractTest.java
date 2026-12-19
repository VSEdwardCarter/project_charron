package com.charron.api.handling.web;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.application.HandlingProfileService;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;
import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingDurationRangeEstimate;
import com.charron.api.handling.domain.StopHandlingRangeEstimate;
import com.charron.api.handling.domain.SystemHandlingDurationDefaults;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Duration;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HandlingProfileWebContractTest {

    private static final UUID ORGANIZATION =
            UUID.randomUUID();

    private static final UUID LOCATION =
            UUID.randomUUID();

    private static final UUID SESSION =
            UUID.randomUUID();

    private HandlingProfileService service;

    private OperationalAuthorizationService authorizationService;

    private CharronPrincipal principal;

    private HandlingProfileController controller;

    @BeforeEach
    void setUp() {

        service = mock(
                HandlingProfileService.class
        );

        authorizationService = mock(
                OperationalAuthorizationService.class
        );

        principal = mock(
                CharronPrincipal.class
        );

        controller = new HandlingProfileController(

                service,

                authorizationService
        );
    }

    // ========================================================
    // Effective handling profile contract
    // ========================================================

    @Test
    void effectiveOrganizationProfileRequiresReadPermission() {

        when(authorizationService.requirePermission(

                principal,
                ORGANIZATION,
                null,
                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        var resolved = StopHandlingRangeEstimate.resolve(

                java.util.EnumSet.allOf(Activity.class),

                HandlingDurationProfile.empty(),

                HandlingDurationProfile.empty(),

                SystemHandlingDurationDefaults.profile()
        );

        when(service.getEffective(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(resolved);

        var response = controller.getEffective(

                ORGANIZATION,

                null,

                null,

                principal
        );

        assertNull(response.locationId());

        assertEquals(600L, response.locationProcessing().minimumSeconds());
        assertEquals(1200L, response.locationProcessing().maximumSeconds());

        assertEquals(1200L, response.unloading().minimumSeconds());
        assertEquals(2700L, response.unloading().maximumSeconds());

        assertEquals(600L, response.loadReconfiguration().minimumSeconds());
        assertEquals(1800L, response.loadReconfiguration().maximumSeconds());

        assertEquals(1800L, response.loading().minimumSeconds());
        assertEquals(3600L, response.loading().maximumSeconds());

        assertEquals(

                HandlingDurationRangeEstimate.Source.CHARRON_ESTIMATED,

                response.loading().source()
        );

        assertEquals(

                StopHandlingRangeEstimate.ResolutionLevel.FALLBACK,

                response.loading().resolutionLevel()
        );

        assertEquals(

                SystemHandlingDurationDefaults.BASIS_REFERENCE,

                response.loading().basisReference()
        );

        verify(service).getEffective(

                ORGANIZATION,

                Optional.empty()
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void effectiveSandboxLocationUsesAuthorizedOrganization() {

        when(authorizationService.requirePermission(

                principal,
                null,
                SESSION,
                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        var resolved = StopHandlingRangeEstimate.resolve(

                java.util.EnumSet.allOf(Activity.class),

                new HandlingDurationProfile(

                        Map.of(

                                Activity.LOADING,

                                HandlingDurationRangeEstimate
                                        .organizationProvided(

                                                DurationRange.zero(),

                                                "location-profile"
                                        )
                        )
                ),

                HandlingDurationProfile.empty(),

                SystemHandlingDurationDefaults.profile()
        );

        when(service.getEffective(

                ORGANIZATION,

                Optional.of(LOCATION)

        )).thenReturn(resolved);

        var response = controller.getEffective(

                null,

                SESSION,

                LOCATION,

                principal
        );

        assertEquals(LOCATION, response.locationId());

        assertEquals(0L, response.loading().minimumSeconds());
        assertEquals(0L, response.loading().maximumSeconds());

        assertEquals(

                StopHandlingRangeEstimate.ResolutionLevel.LOCATION_SPECIFIC,

                response.loading().resolutionLevel()
        );

        assertEquals(

                "location-profile",

                response.loading().basisReference()
        );

        verify(service).getEffective(

                ORGANIZATION,

                Optional.of(LOCATION)
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void effectiveProfileDoesNotResolveWithoutAuthorization() {

        when(authorizationService.requirePermission(

                principal,
                ORGANIZATION,
                null,
                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenThrow(new AccessDeniedException("Access denied"));

        assertThrows(

                AccessDeniedException.class,

                () -> controller.getEffective(

                        ORGANIZATION,

                        null,

                        LOCATION,

                        principal
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Request configuration mapping
    // ========================================================

    @Test
    void mapsAllFourHandlingActivities() {

        var request = new HandlingProfileRequest(

                decimal(0),

                bounds(120, 300),

                bounds(600, 900),

                bounds(180, 720),

                bounds(900, 1800)
        );

        var configuration = request.toConfiguration(

                ORGANIZATION,

                Optional.empty()
        );

        assertEquals(

                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(

                                Activity.LOCATION_PROCESSING,
                                range(120, 300),

                                Activity.UNLOADING,
                                range(600, 900),

                                Activity.LOAD_RECONFIGURATION,
                                range(180, 720),

                                Activity.LOADING,
                                range(900, 1800)
                        )
                ),

                configuration
        );

        assertEquals(
                0L,
                request.requireExpectedRevision()
        );
    }

    @Test
    void mapsPartialLocationConfiguration() {

        var request = loadingRequest(
                1,
                600,
                1200
        );

        var configuration = request.toConfiguration(

                ORGANIZATION,

                Optional.of(LOCATION)
        );

        assertEquals(

                HandlingProfileConfiguration.locationOverride(

                        ORGANIZATION,

                        LOCATION,

                        Map.of(
                                Activity.LOADING,
                                range(600, 1200)
                        )
                ),

                configuration
        );

        assertTrue(
                configuration.durationFor(
                        Activity.UNLOADING
                ).isEmpty()
        );
    }

    @Test
    void preservesExplicitZeroDuration() {

        var request = loadingRequest(
                0,
                0,
                0
        );

        var configuration = request.toConfiguration(

                ORGANIZATION,

                Optional.empty()
        );

        assertEquals(

                Optional.of(range(0, 0)),

                configuration.durationFor(
                        Activity.LOADING
                )
        );

        assertTrue(
                configuration.hasConfiguredDurations()
        );
    }

    @Test
    void permitsAnEmptyReplacementConfiguration() {

        var request = new HandlingProfileRequest(

                decimal(3),

                null,

                null,

                null,

                null
        );

        var configuration = request.toConfiguration(

                ORGANIZATION,

                Optional.empty()
        );

        assertFalse(
                configuration.hasConfiguredDurations()
        );

        assertEquals(
                3L,
                request.requireExpectedRevision()
        );
    }

    // ========================================================
    // Duration validation
    // ========================================================

    @Test
    void rejectsMissingMinimumDuration() {

        assertInvalidBounds(

                new HandlingProfileRequest.RangeRequest(

                        null,

                        decimal(600)
                )
        );
    }

    @Test
    void rejectsMissingMaximumDuration() {

        assertInvalidBounds(

                new HandlingProfileRequest.RangeRequest(

                        decimal(600),

                        null
                )
        );
    }

    @Test
    void rejectsNegativeMinimumDuration() {

        assertInvalidBounds(
                bounds(-1, 600)
        );
    }

    @Test
    void rejectsNegativeMaximumDuration() {

        assertInvalidBounds(
                bounds(0, -1)
        );
    }

    @Test
    void rejectsReversedDurationRange() {

        assertInvalidBounds(
                bounds(900, 600)
        );
    }

    @Test
    void rejectsFractionalDuration() {

        assertInvalidBounds(

                new HandlingProfileRequest.RangeRequest(

                        new BigDecimal("30.5"),

                        decimal(60)
                )
        );
    }

    @Test
    void rejectsDurationOutsideSupportedIntegerRange() {

        assertInvalidBounds(

                new HandlingProfileRequest.RangeRequest(

                        decimal(0),

                        new BigDecimal(
                                "9223372036854775808"
                        )
                )
        );
    }

    // ========================================================
    // Revision validation
    // ========================================================

    @Test
    void rejectsMissingExpectedRevision() {

        assertInvalidRevision(null);
    }

    @Test
    void rejectsNegativeExpectedRevision() {

        assertInvalidRevision(
                decimal(-1)
        );
    }

    @Test
    void rejectsFractionalExpectedRevision() {

        assertInvalidRevision(
                new BigDecimal("1.5")
        );
    }

    @Test
    void rejectsExpectedRevisionOutsideSupportedIntegerRange() {

        assertInvalidRevision(

                new BigDecimal(
                        "9223372036854775808"
                )
        );
    }

    // ========================================================
    // Response mapping
    // ========================================================

    @Test
    void mapsMissingProfileWithoutInventingEstimates() {

        var snapshot =
                HandlingProfileSnapshot.unconfigured(

                        ORGANIZATION,

                        Optional.empty()
                );

        var response =
                HandlingProfileResponse.from(snapshot);

        assertNull(response.profileId());
        assertNull(response.locationId());

        assertEquals(
                0L,
                response.profileRevision()
        );

        assertFalse(response.persisted());
        assertFalse(response.configured());

        assertNull(response.locationProcessing());
        assertNull(response.unloading());
        assertNull(response.loadReconfiguration());
        assertNull(response.loading());
    }

    @Test
    void mapsPersistedEmptyLocationProfile() {

        UUID profileId = UUID.randomUUID();

        var snapshot = new HandlingProfileSnapshot(

                Optional.of(profileId),

                HandlingProfileConfiguration.locationOverride(

                        ORGANIZATION,

                        LOCATION,

                        Map.of()
                ),

                3L
        );

        var response =
                HandlingProfileResponse.from(snapshot);

        assertEquals(profileId, response.profileId());

        assertEquals(LOCATION, response.locationId());

        assertEquals(3L, response.profileRevision());

        assertTrue(response.persisted());

        assertFalse(response.configured());

        assertNull(response.loading());
    }

    @Test
    void mapsAllConfiguredDurations() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        ORGANIZATION,

                        Map.of(

                                Activity.LOCATION_PROCESSING,
                                range(0, 0),

                                Activity.UNLOADING,
                                range(300, 600),

                                Activity.LOAD_RECONFIGURATION,
                                range(120, 240),

                                Activity.LOADING,
                                range(900, 1800)
                        )
                );

        var snapshot = persisted(
                configuration,
                2L
        );

        var response =
                HandlingProfileResponse.from(snapshot);

        assertTrue(response.persisted());
        assertTrue(response.configured());

        assertEquals(
                snapshot.profileId().orElseThrow(),
                response.profileId()
        );

        assertEquals(2L, response.profileRevision());

        assertEquals(

                new HandlingProfileResponse.RangeResponse(
                        0,
                        0
                ),

                response.locationProcessing()
        );

        assertEquals(

                new HandlingProfileResponse.RangeResponse(
                        300,
                        600
                ),

                response.unloading()
        );

        assertEquals(

                new HandlingProfileResponse.RangeResponse(
                        120,
                        240
                ),

                response.loadReconfiguration()
        );

        assertEquals(

                new HandlingProfileResponse.RangeResponse(
                        900,
                        1800
                ),

                response.loading()
        );
    }

    // ========================================================
    // Persistent workspace authorization
    // ========================================================

    @Test
    void organizationRetrievalRequiresReadPermission() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        var snapshot =
                HandlingProfileSnapshot.unconfigured(

                        ORGANIZATION,

                        Optional.empty()
                );

        when(service.get(

                ORGANIZATION,

                Optional.empty()

        )).thenReturn(snapshot);

        var response = controller.get(

                ORGANIZATION,

                null,

                null,

                principal
        );

        assertEquals(

                HandlingProfileResponse.from(snapshot),

                response
        );

        verify(authorizationService).requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA
        );
    }

    @Test
    void organizationModificationRequiresManagementPermission() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES

        )).thenReturn(ORGANIZATION);

        var request = loadingRequest(
                0,
                600,
                1200
        );

        var configuration =
                request.toConfiguration(

                        ORGANIZATION,

                        Optional.empty()
                );

        var snapshot = persisted(
                configuration,
                1L
        );

        when(service.save(

                ORGANIZATION,

                configuration,

                0L

        )).thenReturn(snapshot);

        var response = controller.save(

                ORGANIZATION,

                null,

                null,

                principal,

                request
        );

        assertEquals(

                HandlingProfileResponse.from(snapshot),

                response
        );

        verify(authorizationService).requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES
        );
    }

    // ========================================================
    // Sandbox workspace authorization
    // ========================================================

    @Test
    void sandboxLocationRetrievalUsesAuthorizedOrganization() {

        when(authorizationService.requirePermission(

                principal,

                null,

                SESSION,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenReturn(ORGANIZATION);

        var snapshot =
                HandlingProfileSnapshot.unconfigured(

                        ORGANIZATION,

                        Optional.of(LOCATION)
                );

        when(service.get(

                ORGANIZATION,

                Optional.of(LOCATION)

        )).thenReturn(snapshot);

        var response = controller.get(

                null,

                SESSION,

                LOCATION,

                principal
        );

        assertEquals(

                HandlingProfileResponse.from(snapshot),

                response
        );

        verify(service).get(

                ORGANIZATION,

                Optional.of(LOCATION)
        );
    }

    @Test
    void sandboxLocationModificationUsesAuthorizedOrganization() {

        when(authorizationService.requirePermission(

                principal,

                null,

                SESSION,

                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES

        )).thenReturn(ORGANIZATION);

        var request = loadingRequest(
                2,
                300,
                600
        );

        var configuration =
                request.toConfiguration(

                        ORGANIZATION,

                        Optional.of(LOCATION)
                );

        var snapshot = persisted(
                configuration,
                3L
        );

        when(service.save(

                ORGANIZATION,

                configuration,

                2L

        )).thenReturn(snapshot);

        var response = controller.save(

                null,

                SESSION,

                LOCATION,

                principal,

                request
        );

        assertEquals(

                HandlingProfileResponse.from(snapshot),

                response
        );

        verify(service).save(

                ORGANIZATION,

                configuration,

                2L
        );
    }

    // ========================================================
    // Authorization failures
    // ========================================================

    @Test
    void deniedReadDoesNotInvokeHandlingService() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.READ_OPERATIONAL_DATA

        )).thenThrow(

                new AccessDeniedException("Access denied")
        );

        assertThrows(

                AccessDeniedException.class,

                () -> controller.get(

                        ORGANIZATION,

                        null,

                        LOCATION,

                        principal
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void deniedModificationDoesNotInvokeHandlingService() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES

        )).thenThrow(

                new AccessDeniedException("Access denied")
        );

        assertThrows(

                AccessDeniedException.class,

                () -> controller.save(

                        ORGANIZATION,

                        null,

                        LOCATION,

                        principal,

                        loadingRequest(0, 300, 600)
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void authorizedInvalidRequestDoesNotInvokeHandlingService() {

        when(authorizationService.requirePermission(

                principal,

                ORGANIZATION,

                null,

                OrganizationPermission.MANAGE_HANDLING_DURATION_PROFILES

        )).thenReturn(ORGANIZATION);

        assertThrows(

                IllegalArgumentException.class,

                () -> controller.save(

                        ORGANIZATION,

                        null,

                        null,

                        principal,

                        loadingRequest(0, 600, 300)
                )
        );

        verifyNoInteractions(service);
    }

    // ========================================================
    // Exception response contracts
    // ========================================================

    @Test
    void invalidConfigurationProducesBadRequest() {

        var handler =
                new HandlingProfileExceptionHandler();

        var result = handler.handleInvalidConfiguration(

                new IllegalArgumentException(
                        "Invalid duration range"
                )
        );

        assertEquals(

                HttpStatus.BAD_REQUEST.value(),

                result.getStatus()
        );

        assertEquals(

                "INVALID_HANDLING_DURATION_PROFILE",

                result.getProperties().get("code")
        );
    }

    @Test
    void missingLocationProducesNotFound() {

        var handler =
                new HandlingProfileExceptionHandler();

        var result =
                handler.handleLocationNotFound();

        assertEquals(

                HttpStatus.NOT_FOUND.value(),

                result.getStatus()
        );

        assertEquals(

                "OPERATIONAL_LOCATION_NOT_FOUND",

                result.getProperties().get("code")
        );
    }

    @Test
    void revisionConflictRequiresRefreshingConfiguration() {

        var handler =
                new HandlingProfileExceptionHandler();

        var result =
                handler.handleRevisionConflict();

        assertEquals(

                HttpStatus.CONFLICT.value(),

                result.getStatus()
        );

        assertEquals(

                "HANDLING_PROFILE_REVISION_CHANGED",

                result.getProperties().get("code")
        );

        assertEquals(

                Boolean.TRUE,

                result.getProperties().get(
                        "refreshRequired"
                )
        );

        assertEquals(

                Boolean.FALSE,

                result.getProperties().get(
                        "retryable"
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static HandlingProfileRequest loadingRequest(

            long revision,

            long minimum,

            long maximum

    ) {

        return new HandlingProfileRequest(

                decimal(revision),

                null,

                null,

                null,

                bounds(minimum, maximum)
        );
    }

    private static HandlingProfileRequest.RangeRequest bounds(

            long minimum,

            long maximum

    ) {

        return new HandlingProfileRequest.RangeRequest(

                decimal(minimum),

                decimal(maximum)
        );
    }

    private static BigDecimal decimal(long value) {

        return BigDecimal.valueOf(value);
    }

    private static DurationRange range(

            long minimum,

            long maximum

    ) {

        return new DurationRange(

                Duration.ofSeconds(minimum),

                Duration.ofSeconds(maximum)
        );
    }

    private static HandlingProfileSnapshot persisted(

            HandlingProfileConfiguration configuration,

            long revision

    ) {

        return new HandlingProfileSnapshot(

                Optional.of(UUID.randomUUID()),

                configuration,

                revision
        );
    }

    private static void assertInvalidBounds(
            HandlingProfileRequest.RangeRequest bounds
    ) {

        var request = new HandlingProfileRequest(

                decimal(0),

                null,

                null,

                null,

                bounds
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> request.toConfiguration(

                        ORGANIZATION,

                        Optional.empty()
                )
        );
    }

    private static void assertInvalidRevision(
            BigDecimal revision
    ) {

        var request = new HandlingProfileRequest(

                revision,

                null,

                null,

                null,

                null
        );

        assertThrows(

                IllegalArgumentException.class,

                request::requireExpectedRevision
        );
    }
}