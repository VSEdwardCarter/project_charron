package com.charron.api.security.tenant.infrastructure;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.application.HandlingProfileRepository;
import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;
import com.charron.api.handling.domain.StopHandlingDurationEstimate.Activity;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityHandlingProfileRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private HandlingProfileRepository handlingProfileRepository;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;
    private UUID organizationB;

    private UUID locationA;
    private UUID locationB;

    private TenantContext contextA;
    private TenantContext contextB;

    // ========================================================
    // Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        assertEquals(

                "charron_test_runtime",

                jdbcTemplate.queryForObject(

                        "SELECT current_user",

                        String.class
                )
        );

        assertEquals(

                "charron_test",

                jdbcTemplate.queryForObject(

                        "SELECT current_database()",

                        String.class
                )
        );

        DriverManagerDataSource source =
                new DriverManagerDataSource();

        source.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/charron_test"
        );

        source.setUsername("charron_test");

        source.setPassword("charron_test_only");

        adminJdbc = new JdbcTemplate(source);

        assertEquals(

                "charron_test",

                adminJdbc.queryForObject(

                        "SELECT current_database()",

                        String.class
                )
        );

        assertEquals(

                "charron_test",

                adminJdbc.queryForObject(

                        "SELECT current_user",

                        String.class
                )
        );

        organizationA =
                OrganizationTestFixture.create(adminJdbc);

        organizationB =
                OrganizationTestFixture.create(adminJdbc);

        locationA = createLocation(
                organizationA
        );

        locationB = createLocation(
                organizationB
        );

        contextA = createContext(organizationA);

        contextB = createContext(organizationB);
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbc == null) {

            return;
        }

        try {

            OrganizationTestFixture.deleteOperationalFixtures(

                    adminJdbc,

                    organizationA
            );

        } finally {

            OrganizationTestFixture.deleteOperationalFixtures(

                    adminJdbc,

                    organizationB
            );
        }
    }

    // ========================================================
    // Handling profile repository integration
    // ========================================================

    @Test
    void repositoryDistinguishesMissingAndEmptyProfiles() {

        inTenant(contextA, () -> {

            assertTrue(
                    handlingProfileRepository.findByScope(
                            organizationA,
                            Optional.empty()
                    ).isEmpty()
            );

            var configuration =
                    HandlingProfileConfiguration.organizationDefault(
                            organizationA,
                            Map.of()
                    );

            var saved = handlingProfileRepository.save(
                    organizationA,
                    configuration,
                    0L
            ).orElseThrow();

            assertTrue(saved.isPersisted());

            assertTrue(saved.profileId().isPresent());

            assertEquals(
                    1L,
                    saved.profileRevision()
            );

            assertEquals(
                    configuration,
                    saved.configuration()
            );

            assertEquals(
                    saved,
                    handlingProfileRepository.findByScope(
                            organizationA,
                            Optional.empty()
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryRoundTripsAllConfiguredDurationRanges() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        organizationA,

                        Map.of(

                                Activity.LOCATION_PROCESSING,
                                durationRange(120, 300),

                                Activity.UNLOADING,
                                durationRange(600, 1200),

                                Activity.LOAD_RECONFIGURATION,
                                durationRange(180, 720),

                                Activity.LOADING,
                                durationRange(900, 1800)
                        )
                );

        HandlingProfileSnapshot saved =
                inTenant(contextA, () ->
                        handlingProfileRepository.save(
                                organizationA,
                                configuration,
                                0L
                        ).orElseThrow()
                );

        HandlingProfileSnapshot retrieved =
                inTenant(contextA, () ->
                        handlingProfileRepository.findByScope(
                                organizationA,
                                Optional.empty()
                        ).orElseThrow()
                );

        assertEquals(configuration, retrieved.configuration());

        assertEquals(saved, retrieved);

        assertEquals(1L, retrieved.profileRevision());
    }

    @Test
    void repositoryPreservesExplicitZeroAndUnconfiguredActivities() {

        var configuration =
                HandlingProfileConfiguration.locationOverride(

                        organizationA,

                        locationA,

                        Map.of(
                                Activity.LOCATION_PROCESSING,
                                durationRange(0, 0)
                        )
                );

        inTenant(contextA, () -> {

            handlingProfileRepository.save(
                    organizationA,
                    configuration,
                    0L
            ).orElseThrow();

            var retrieved =
                    handlingProfileRepository.findByScope(
                            organizationA,
                            Optional.of(locationA)
                    ).orElseThrow();

            assertEquals(

                    Optional.of(durationRange(0, 0)),

                    retrieved.configuration().durationFor(
                            Activity.LOCATION_PROCESSING
                    )
            );

            assertTrue(
                    retrieved.configuration().durationFor(
                            Activity.LOADING
                    ).isEmpty()
            );

            assertEquals(configuration, retrieved.configuration());

            return null;
        });
    }

    @Test
    void repositoryRejectsStaleCreationAndModification() {

        var original =
                HandlingProfileConfiguration.organizationDefault(

                        organizationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(600, 900)
                        )
                );

        var modified =
                HandlingProfileConfiguration.organizationDefault(

                        organizationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(1200, 1800)
                        )
                );

        inTenant(contextA, () -> {

            var first = handlingProfileRepository.save(
                    organizationA,
                    original,
                    0L
            ).orElseThrow();

            assertTrue(
                    handlingProfileRepository.save(
                            organizationA,
                            modified,
                            0L
                    ).isEmpty()
            );

            var second = handlingProfileRepository.save(
                    organizationA,
                    modified,
                    first.profileRevision()
            ).orElseThrow();

            assertEquals(
                    2L,
                    second.profileRevision()
            );

            assertEquals(first.profileId(), second.profileId());

            assertTrue(
                    handlingProfileRepository.save(
                            organizationA,
                            original,
                            first.profileRevision()
                    ).isEmpty()
            );

            assertEquals(

                    second,

                    handlingProfileRepository.findByScope(
                            organizationA,
                            Optional.empty()
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryPreservesRevisionWhenConfigurationIsUnchanged() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        organizationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(600, 900)
                        )
                );

        inTenant(contextA, () -> {

            var first = handlingProfileRepository.save(
                    organizationA,
                    configuration,
                    0L
            ).orElseThrow();

            var unchanged = handlingProfileRepository.save(
                    organizationA,
                    configuration,
                    first.profileRevision()
            ).orElseThrow();

            assertEquals(first, unchanged);

            return null;
        });
    }

    @Test
    void repositoryCanClearPreviouslyConfiguredDurations() {

        var configured =
                HandlingProfileConfiguration.locationOverride(

                        organizationA,

                        locationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(600, 900)
                        )
                );

        var cleared =
                HandlingProfileConfiguration.locationOverride(
                        organizationA,
                        locationA,
                        Map.of()
                );

        inTenant(contextA, () -> {

            var first = handlingProfileRepository.save(
                    organizationA,
                    configured,
                    0L
            ).orElseThrow();

            var second = handlingProfileRepository.save(
                    organizationA,
                    cleared,
                    first.profileRevision()
            ).orElseThrow();

            assertEquals(
                    2L,
                    second.profileRevision()
            );

            assertEquals(first.profileId(), second.profileId());

            assertTrue(second.isPersisted());

            assertFalse(
                    second.configuration().hasConfiguredDurations()
            );

            assertTrue(
                    second.toHandlingDurationProfile().isEmpty()
            );

            assertEquals(

                    second,

                    handlingProfileRepository.findByScope(
                            organizationA,
                            Optional.of(locationA)
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryKeepsOrganizationAndLocationRevisionsIndependent() {

        var organizationDefault =
                HandlingProfileConfiguration.organizationDefault(

                        organizationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(600, 900)
                        )
                );

        var locationOverride =
                HandlingProfileConfiguration.locationOverride(

                        organizationA,

                        locationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(300, 600)
                        )
                );

        var modifiedDefault =
                HandlingProfileConfiguration.organizationDefault(

                        organizationA,

                        Map.of(
                                Activity.LOADING,
                                durationRange(900, 1800)
                        )
                );

        inTenant(contextA, () -> {

            var defaultProfile = handlingProfileRepository.save(
                    organizationA,
                    organizationDefault,
                    0L
            ).orElseThrow();

            var locationProfile = handlingProfileRepository.save(
                    organizationA,
                    locationOverride,
                    0L
            ).orElseThrow();

            assertNotEquals(
                    defaultProfile.profileId(),
                    locationProfile.profileId()
            );

            var modified = handlingProfileRepository.save(
                    organizationA,
                    modifiedDefault,
                    defaultProfile.profileRevision()
            ).orElseThrow();

            assertEquals(2L, modified.profileRevision());

            assertEquals(

                    locationProfile,

                    handlingProfileRepository.findByScope(
                            organizationA,
                            Optional.of(locationA)
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryBatchRetrievalReturnsOnlyRequestedLocationProfiles() {

        UUID secondLocationA =
                createLocation(organizationA);

        UUID unconfiguredLocationA =
                createLocation(organizationA);

        inTenant(contextA, () -> {

            handlingProfileRepository.save(

                    organizationA,

                    HandlingProfileConfiguration.organizationDefault(
                            organizationA,
                            Map.of(
                                    Activity.LOADING,
                                    durationRange(600, 900)
                            )
                    ),

                    0L

            ).orElseThrow();

            var first = handlingProfileRepository.save(

                    organizationA,

                    HandlingProfileConfiguration.locationOverride(
                            organizationA,
                            locationA,
                            Map.of(
                                    Activity.LOADING,
                                    durationRange(120, 240)
                            )
                    ),

                    0L

            ).orElseThrow();

            var second = handlingProfileRepository.save(

                    organizationA,

                    HandlingProfileConfiguration.locationOverride(
                            organizationA,
                            secondLocationA,
                            Map.of(
                                    Activity.UNLOADING,
                                    durationRange(300, 600)
                            )
                    ),

                    0L

            ).orElseThrow();

            var results =
                    handlingProfileRepository.findLocationProfiles(

                            organizationA,

                            Set.of(
                                    locationA,
                                    secondLocationA,
                                    unconfiguredLocationA,
                                    locationB
                            )
                    );

            assertEquals(

                    Map.of(
                            locationA, first,
                            secondLocationA, second
                    ),

                    results
            );

            assertTrue(
                    handlingProfileRepository.findLocationProfiles(
                            organizationA,
                            Set.of()
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void repositoryCannotReadAnotherOrganizationsProfiles() {

        inTenant(contextB, () -> {

            handlingProfileRepository.save(

                    organizationB,

                    HandlingProfileConfiguration.organizationDefault(
                            organizationB,
                            Map.of(
                                    Activity.LOADING,
                                    durationRange(1800, 3600)
                            )
                    ),

                    0L

            ).orElseThrow();

            handlingProfileRepository.save(

                    organizationB,

                    HandlingProfileConfiguration.locationOverride(
                            organizationB,
                            locationB,
                            Map.of(
                                    Activity.LOADING,
                                    durationRange(300, 600)
                            )
                    ),

                    0L

            ).orElseThrow();

            return null;
        });

        inTenant(contextA, () -> {

            assertTrue(
                    handlingProfileRepository.findByScope(
                            organizationB,
                            Optional.empty()
                    ).isEmpty()
            );

            assertTrue(
                    handlingProfileRepository.findByScope(
                            organizationB,
                            Optional.of(locationB)
                    ).isEmpty()
            );

            assertTrue(
                    handlingProfileRepository.findLocationProfiles(
                            organizationB,
                            Set.of(locationB)
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void repositoryRejectsCrossOrganizationConfiguration() {

        var configuration =
                HandlingProfileConfiguration.organizationDefault(

                        organizationB,

                        Map.of(
                                Activity.LOADING,
                                durationRange(600, 900)
                        )
                );

        assertThrows(

                IllegalArgumentException.class,

                () -> inTenant(contextA, () ->
                        handlingProfileRepository.save(
                                organizationA,
                                configuration,
                                0L
                        )
                )
        );
    }

    private static DurationRange durationRange(

            long minimumSeconds,

            long maximumSeconds

    ) {

        return new DurationRange(

                Duration.ofSeconds(minimumSeconds),

                Duration.ofSeconds(maximumSeconds)
        );
    }

    // ========================================================
    // Runtime privileges
    // ========================================================

    @Test
    void runtimePrivilegesAreRestricted() {

        assertPrivilege("SELECT", true);

        assertPrivilege("INSERT", true);

        assertPrivilege("UPDATE", true);

        assertPrivilege("DELETE", false);

        assertPrivilege("TRUNCATE", false);
    }

    @Test
    void tableRequiresForcedRowLevelSecurity() {

        Boolean forced =
                adminJdbc.queryForObject("""

                        SELECT
                            relrowsecurity
                            AND relforcerowsecurity
                        FROM pg_class
                        WHERE oid =
                            'public.handling_duration_profiles'
                                ::regclass

                        """,

                        Boolean.class
                );

        assertEquals(Boolean.TRUE, forced);
    }

    // ========================================================
    // Organization and location profiles
    // ========================================================

    @Test
    void runtimeCanCreateUnconfiguredOrganizationProfile() {

        UUID profileId = UUID.randomUUID();

        inTenant(contextA, () -> {

            assertEquals(

                    1,

                    insertProfile(

                            jdbcTemplate,

                            profileId,

                            organizationA,

                            null
                    )
            );

            assertEquals(

                    1L,

                    revision(profileId)
            );

            assertEquals(

                    0,

                    configuredValues(profileId)
            );

            return null;
        });
    }

    @Test
    void locationProfileDoesNotRequireOrganizationDefault() {

        UUID profileId = UUID.randomUUID();

        inTenant(contextA, () -> {

            assertEquals(

                    1,

                    insertProfile(

                            jdbcTemplate,

                            profileId,

                            organizationA,

                            locationA
                    )
            );

            assertEquals(

                    1L,

                    revision(profileId)
            );

            return null;
        });
    }

    @Test
    void organizationAndLocationProfilesCanCoexist() {

        inTenant(contextA, () -> {

            insertProfile(

                    jdbcTemplate,

                    UUID.randomUUID(),

                    organizationA,

                    null
            );

            insertProfile(

                    jdbcTemplate,

                    UUID.randomUUID(),

                    organizationA,

                    locationA
            );

            assertEquals(

                    2,

                    count(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void onlyOneOrganizationDefaultIsPermitted() {

        insertProfile(

                adminJdbc,

                UUID.randomUUID(),

                organizationA,

                null
        );

        assertSqlState(

                "23505",

                () -> inTenant(contextA, () ->

                        insertProfile(

                                jdbcTemplate,

                                UUID.randomUUID(),

                                organizationA,

                                null
                        )
                )
        );
    }

    @Test
    void onlyOneProfilePerLocationIsPermitted() {

        insertProfile(

                adminJdbc,

                UUID.randomUUID(),

                organizationA,

                locationA
        );

        assertSqlState(

                "23505",

                () -> inTenant(contextA, () ->

                        insertProfile(

                                jdbcTemplate,

                                UUID.randomUUID(),

                                organizationA,

                                locationA
                        )
                )
        );
    }

    // ========================================================
    // Tenant isolation
    // ========================================================

    @Test
    void organizationsCanOnlyReadTheirOwnProfiles() {

        insertProfile(

                adminJdbc,

                UUID.randomUUID(),

                organizationA,

                locationA
        );

        insertProfile(

                adminJdbc,

                UUID.randomUUID(),

                organizationB,

                locationB
        );

        inTenant(contextA, () -> {

            assertEquals(

                    1,

                    count(jdbcTemplate, organizationA)
            );

            assertEquals(

                    0,

                    count(jdbcTemplate, organizationB)
            );

            return null;
        });

        inTenant(contextB, () -> {

            assertEquals(

                    0,

                    count(jdbcTemplate, organizationA)
            );

            assertEquals(

                    1,

                    count(jdbcTemplate, organizationB)
            );

            return null;
        });
    }

    @Test
    void missingTenantContextCannotReadProfiles() {

        insertProfile(

                adminJdbc,

                UUID.randomUUID(),

                organizationA,

                null
        );

        inTransaction(() -> {

            assertEquals(

                    0,

                    count(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void missingTenantContextCannotInsertProfile() {

        assertSqlState(

                "42501",

                () -> inTransaction(() ->

                        insertProfile(

                                jdbcTemplate,

                                UUID.randomUUID(),

                                organizationA,

                                null
                        )
                )
        );
    }

    @Test
    void crossOrganizationInsertIsRejected() {

        assertSqlState(

                "42501",

                () -> inTenant(contextA, () ->

                        insertProfile(

                                jdbcTemplate,

                                UUID.randomUUID(),

                                organizationB,

                                null
                        )
                )
        );
    }

    @Test
    void crossOrganizationLocationAssociationIsRejected() {

        assertSqlState(

                "23503",

                () -> inTenant(contextA, () ->

                        insertProfile(

                                jdbcTemplate,

                                UUID.randomUUID(),

                                organizationA,

                                locationB
                        )
                )
        );
    }

    @Test
    void crossOrganizationUpdateAffectsNoRows() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationB,

                null
        );

        inTenant(contextA, () -> {

            assertEquals(

                    0,

                    updateLoading(

                            profileId,

                            1200L,

                            1800L
                    )
            );

            return null;
        });
    }

    @Test
    void runtimeCannotDeleteProfile() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        assertSqlState(

                "42501",

                () -> inTenant(contextA, () ->

                        jdbcTemplate.update("""

                                DELETE FROM
                                    public.handling_duration_profiles
                                WHERE id = ?

                                """,

                                profileId
                        )
                )
        );

        assertEquals(

                1,

                count(adminJdbc, organizationA)
        );
    }

    // ========================================================
    // Duration constraints
    // ========================================================

    @Test
    void explicitZeroDurationIsPermitted() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        inTenant(contextA, () -> {

            assertEquals(

                    1,

                    updateLoading(

                            profileId,

                            0L,

                            0L
                    )
            );

            assertEquals(

                    2,

                    configuredValues(profileId)
            );

            return null;
        });
    }

    @Test
    void incompleteDurationRangeIsRejected() {

        assertInvalidLoading(
                null,
                1800L
        );

        assertInvalidLoading(
                1200L,
                null
        );
    }

    @Test
    void negativeDurationRangeIsRejected() {

        assertInvalidLoading(
                -1L,
                1800L
        );

        assertInvalidLoading(
                0L,
                -1L
        );
    }

    @Test
    void reversedDurationRangeIsRejected() {

        assertInvalidLoading(
                1800L,
                1200L
        );
    }

    @Test
    void everyHandlingActivityEnforcesRangeConstraints() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        for (String update : new String[] {

                """
                UPDATE public.handling_duration_profiles
                SET location_processing_minimum_seconds = -1,
                    location_processing_maximum_seconds = 60
                WHERE id = ?
                """,

                """
                UPDATE public.handling_duration_profiles
                SET unloading_minimum_seconds = 120,
                    unloading_maximum_seconds = 60
                WHERE id = ?
                """,

                """
                UPDATE public.handling_duration_profiles
                SET load_reconfiguration_minimum_seconds = NULL,
                    load_reconfiguration_maximum_seconds = 60
                WHERE id = ?
                """

        }) {

            assertSqlState(

                    "23514",

                    () -> inTenant(contextA, () ->

                            jdbcTemplate.update(

                                    update,

                                    profileId
                            )
                    )
            );
        }
    }

    // ========================================================
    // Profile revision tracking
    // ========================================================

    @Test
    void changingDurationIncrementsRevision() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        inTenant(contextA, () -> {

            assertEquals(

                    1L,

                    revision(profileId)
            );

            updateLoading(

                    profileId,

                    1200L,

                    1800L
            );

            assertEquals(

                    2L,

                    revision(profileId)
            );

            return null;
        });
    }

    @Test
    void unchangedValuesDoNotIncrementRevision() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        inTenant(contextA, () -> {

            updateLoading(

                    profileId,

                    1200L,

                    1800L
            );

            updateLoading(

                    profileId,

                    1200L,

                    1800L
            );

            assertEquals(

                    2L,

                    revision(profileId)
            );

            return null;
        });
    }

    @Test
    void clearingEstimatePreservesProfileIdentityAndRevision() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        inTenant(contextA, () -> {

            updateLoading(

                    profileId,

                    1200L,

                    1800L
            );

            updateLoading(

                    profileId,

                    null,

                    null
            );

            assertEquals(

                    3L,

                    revision(profileId)
            );

            assertEquals(

                    0,

                    configuredValues(profileId)
            );

            assertEquals(

                    1,

                    count(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void organizationAndLocationRevisionsAreIndependent() {

        UUID defaultProfile = UUID.randomUUID();

        UUID locationProfile = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                defaultProfile,

                organizationA,

                null
        );

        insertProfile(

                adminJdbc,

                locationProfile,

                organizationA,

                locationA
        );

        inTenant(contextA, () -> {

            updateLoading(

                    defaultProfile,

                    1200L,

                    1800L
            );

            assertEquals(

                    2L,

                    revision(defaultProfile)
            );

            assertEquals(

                    1L,

                    revision(locationProfile)
            );

            return null;
        });
    }

    @Test
    void runtimeCannotManipulateProfileRevision() {

        UUID profileId = UUID.randomUUID();

        inTenant(contextA, () -> {

            jdbcTemplate.update("""

                    INSERT INTO public.handling_duration_profiles (
                        id,
                        organization_id,
                        profile_revision
                    )
                    VALUES (?, ?, 999)

                    """,

                    profileId,

                    organizationA
            );

            assertEquals(

                    1L,

                    revision(profileId)
            );

            jdbcTemplate.update("""

                    UPDATE public.handling_duration_profiles
                    SET profile_revision = 999
                    WHERE id = ?

                    """,

                    profileId
            );

            assertEquals(

                    1L,

                    revision(profileId)
            );

            return null;
        });
    }

    // ========================================================
    // Profile identity immutability
    // ========================================================

    @Test
    void profileIdentityCannotChange() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        assertSqlState(

                "23514",

                () -> inTenant(contextA, () ->

                        jdbcTemplate.update("""

                                UPDATE
                                    public.handling_duration_profiles
                                SET id = ?
                                WHERE id = ?

                                """,

                                UUID.randomUUID(),

                                profileId
                        )
                )
        );
    }

    @Test
    void profileLocationScopeCannotChange() {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        assertSqlState(

                "23514",

                () -> inTenant(contextA, () ->

                        jdbcTemplate.update("""

                                UPDATE
                                    public.handling_duration_profiles
                                SET location_id = ?
                                WHERE id = ?

                                """,

                                locationA,

                                profileId
                        )
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private UUID createLocation(UUID organizationId) {

        UUID locationId = UUID.randomUUID();

        adminJdbc.update("""

                INSERT INTO public.operational_locations (
                    id,
                    organization_id,
                    name,
                    location_type,
                    country_code,
                    latitude,
                    longitude,
                    coordinate_source
                )
                VALUES (
                    ?, ?, ?,
                    'WAREHOUSE',
                    'US',
                    39.7,
                    -104.9,
                    'USER_PROVIDED'
                )

                """,

                locationId,

                organizationId,

                "Test Location " + locationId
        );

        return locationId;
    }

    private int insertProfile(

            JdbcTemplate template,

            UUID profileId,

            UUID organizationId,

            UUID locationId

    ) {

        return template.update("""

                INSERT INTO public.handling_duration_profiles (
                    id,
                    organization_id,
                    location_id
                )
                VALUES (?, ?, ?)

                """,

                profileId,

                organizationId,

                locationId
        );
    }

    private int updateLoading(

            UUID profileId,

            Long minimumSeconds,

            Long maximumSeconds

    ) {

        return jdbcTemplate.update("""

                UPDATE public.handling_duration_profiles
                SET loading_minimum_seconds = ?,
                    loading_maximum_seconds = ?
                WHERE id = ?

                """,

                minimumSeconds,

                maximumSeconds,

                profileId
        );
    }

    private long revision(UUID profileId) {

        return jdbcTemplate.queryForObject("""

                SELECT profile_revision
                FROM public.handling_duration_profiles
                WHERE id = ?

                """,

                Long.class,

                profileId
        );
    }

    private int count(

            JdbcTemplate template,

            UUID organizationId

    ) {

        return template.queryForObject("""

                SELECT COUNT(*)
                FROM public.handling_duration_profiles
                WHERE organization_id = ?

                """,

                Integer.class,

                organizationId
        );
    }

    private int configuredValues(UUID profileId) {

        return jdbcTemplate.queryForObject("""

                SELECT num_nonnulls(
                    location_processing_minimum_seconds,
                    location_processing_maximum_seconds,
                    unloading_minimum_seconds,
                    unloading_maximum_seconds,
                    load_reconfiguration_minimum_seconds,
                    load_reconfiguration_maximum_seconds,
                    loading_minimum_seconds,
                    loading_maximum_seconds
                )
                FROM public.handling_duration_profiles
                WHERE id = ?

                """,

                Integer.class,

                profileId
        );
    }

    private void assertInvalidLoading(

            Long minimumSeconds,

            Long maximumSeconds

    ) {

        UUID profileId = UUID.randomUUID();

        insertProfile(

                adminJdbc,

                profileId,

                organizationA,

                null
        );

        try {

            assertSqlState(

                    "23514",

                    () -> inTenant(contextA, () ->

                            updateLoading(

                                    profileId,

                                    minimumSeconds,

                                    maximumSeconds
                            )
                    )
            );

        } finally {

            adminJdbc.update("""

                    DELETE FROM public.handling_duration_profiles
                    WHERE id = ?
                      AND organization_id = ?

                    """,

                    profileId,

                    organizationA
            );
        }
    }

    private void assertPrivilege(

            String privilege,

            boolean expected

    ) {

        Boolean actual =
                jdbcTemplate.queryForObject("""

                        SELECT has_table_privilege(
                            current_user,
                            'public.handling_duration_profiles',
                            ?
                        )

                        """,

                        Boolean.class,

                        privilege
                );

        assertEquals(expected, actual, privilege);
    }

    private TenantContext createContext(
            UUID organizationId
    ) {

        return new TenantContext(

                UUID.randomUUID(),

                organizationId,

                UUID.randomUUID(),

                OrganizationRole.OWNER,

                Set.of()
        );
    }

    private <T> T inTenant(

            TenantContext context,

            Supplier<T> operation

    ) {

        TenantContextHolder.establish(context);

        try {

            return inTransaction(operation);

        } finally {

            TenantContextHolder.clear();
        }
    }

    private <T> T inTransaction(
            Supplier<T> operation
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        return transaction.execute(

                status -> operation.get()
        );
    }

    private void assertSqlState(

            String expectedState,

            Runnable operation

    ) {

        DataAccessException exception =
                assertThrows(

                        DataAccessException.class,

                        operation::run
                );

        Throwable cause = exception;

        while (cause != null) {

            if (cause instanceof SQLException sqlException) {

                assertEquals(

                        expectedState,

                        sqlException.getSQLState(),

                        sqlException.getMessage()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail(
                "Expected underlying SQLException",
                exception
        );
    }
}