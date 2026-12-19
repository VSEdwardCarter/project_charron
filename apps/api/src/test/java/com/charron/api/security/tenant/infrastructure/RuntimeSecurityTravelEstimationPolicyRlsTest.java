package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.travel.application.TravelEstimationPolicyRepository;
import com.charron.api.travel.domain.TravelEstimationPolicy;
import com.charron.api.travel.domain.SystemGeographicTravelTimeDefaults;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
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
class RuntimeSecurityTravelEstimationPolicyRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TravelEstimationPolicyRepository repository;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;

    private UUID organizationB;

    private TenantContext contextA;

    private TenantContext contextB;

    @BeforeEach
    void setUp() {

        assertTrue(TenantContextHolder.current().isEmpty());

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

        var source = new DriverManagerDataSource();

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

        organizationA =
                OrganizationTestFixture.create(adminJdbc);

        organizationB =
                OrganizationTestFixture.create(adminJdbc);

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

            deleteFixtures(organizationA);

        } finally {

            deleteFixtures(organizationB);
        }
    }

    // ========================================================
    // Policy persistence
    // ========================================================

    @Test
    void absentPolicyDoesNotCreateDatabaseRecord() {

        inTenant(contextA, () -> {

            assertTrue(

                    repository.findByOrganizationId(
                            organizationA
                    ).isEmpty()
            );

            return null;
        });

        assertEquals(
                0,
                count(organizationA)
        );
    }

    @Test
    void persistsAndRetrievesCompleteConfiguration() {

        var policy = configuredPolicy(
                organizationA,
                10.0
        );

        var saved = inTenant(contextA, () ->

                repository.save(

                        organizationA,

                        policy,

                        0L

                ).orElseThrow()
        );

        assertEquals(
                1L,
                saved.policyRevision()
        );

        assertEquals(
                policy,
                saved.policy()
        );

        var retrieved = inTenant(contextA, () ->

                repository.findByOrganizationId(
                        organizationA
                ).orElseThrow()
        );

        assertEquals(
                saved,
                retrieved
        );

        assertEquals(
                1,
                count(organizationA)
        );
    }

    @Test
    void revisionChangesOnlyWhenConfigurationChanges() {

        var original = configuredPolicy(
                organizationA,
                10.0
        );

        inTenant(contextA, () -> {

            var initial = repository.save(

                    organizationA,

                    original,

                    0L

            ).orElseThrow();

            var unchanged = repository.save(

                    organizationA,

                    original,

                    1L

            ).orElseThrow();

            assertEquals(
                    initial,
                    unchanged
            );

            var replacement = configuredPolicy(
                    organizationA,
                    12.0
            );

            var revised = repository.save(

                    organizationA,

                    replacement,

                    1L

            ).orElseThrow();

            assertEquals(
                    2L,
                    revised.policyRevision()
            );

            assertEquals(
                    replacement,
                    revised.policy()
            );

            return null;
        });
    }

    @Test
    void rejectsDuplicateCreationAndStaleRevision() {

        var policy = configuredPolicy(
                organizationA,
                10.0
        );

        var revised = configuredPolicy(
                organizationA,
                12.0
        );

        inTenant(contextA, () -> {

            repository.save(
                    organizationA,
                    policy,
                    0L
            ).orElseThrow();

            assertTrue(

                    repository.save(
                            organizationA,
                            revised,
                            0L
                    ).isEmpty()
            );

            repository.save(
                    organizationA,
                    revised,
                    1L
            ).orElseThrow();

            assertTrue(

                    repository.save(
                            organizationA,
                            policy,
                            1L
                    ).isEmpty()
            );

            var current = repository.findByOrganizationId(
                    organizationA
            ).orElseThrow();

            assertEquals(
                    revised,
                    current.policy()
            );

            assertEquals(
                    2L,
                    current.policyRevision()
            );

            return null;
        });
    }

    @Test
    void clearingConfigurationPreservesPolicyAndRevision() {

        inTenant(contextA, () -> {

            repository.save(

                    organizationA,

                    configuredPolicy(
                            organizationA,
                            10.0
                    ),

                    0L

            ).orElseThrow();

            var cleared = repository.save(

                    organizationA,

                    TravelEstimationPolicy.unconfigured(
                            organizationA
                    ),

                    1L

            ).orElseThrow();

            assertEquals(
                    2L,
                    cleared.policyRevision()
            );

            assertTrue(cleared.isPersisted());

            assertFalse(cleared.policy().isConfigured());

            assertEquals(

                    SystemGeographicTravelTimeDefaults.model(),

                    cleared.effectiveModel()
            );

            return null;
        });

        assertEquals(
                1,
                count(organizationA)
        );
    }

    // ========================================================
    // Transaction protection
    // ========================================================

    @Test
    void repositorySaveRequiresTransaction() {

        assertThrows(

                IllegalTransactionStateException.class,

                () -> repository.save(

                        organizationA,

                        configuredPolicy(
                                organizationA,
                                10.0
                        ),

                        0L
                )
        );
    }

    // ========================================================
    // Tenant isolation
    // ========================================================

    @Test
    void organizationsCanReadOnlyTheirOwnPolicy() {

        createPolicy(contextA, organizationA);

        createPolicy(contextB, organizationB);

        inTenant(contextA, () -> {

            assertTrue(

                    repository.findByOrganizationId(
                            organizationA
                    ).isPresent()
            );

            assertTrue(

                    repository.findByOrganizationId(
                            organizationB
                    ).isEmpty()
            );

            return null;
        });

        inTenant(contextB, () -> {

            assertTrue(

                    repository.findByOrganizationId(
                            organizationB
                    ).isPresent()
            );

            assertTrue(

                    repository.findByOrganizationId(
                            organizationA
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void cannotInsertPolicyForAnotherOrganization() {

        assertSqlState("42501", () ->

                inTenant(contextA, () ->

                        repository.save(

                                organizationB,

                                configuredPolicy(
                                        organizationB,
                                        10.0
                                ),

                                0L
                        )
                )
        );

        assertEquals(
                0,
                count(organizationB)
        );
    }

    @Test
    void cannotUpdateAnotherOrganizationsPolicy() {

        createPolicy(contextB, organizationB);

        inTenant(contextA, () -> {

            assertTrue(

                    repository.save(

                            organizationB,

                            configuredPolicy(
                                    organizationB,
                                    12.0
                            ),

                            1L

                    ).isEmpty()
            );

            return null;
        });

        inTenant(contextB, () -> {

            var snapshot = repository.findByOrganizationId(
                    organizationB
            ).orElseThrow();

            assertEquals(
                    1L,
                    snapshot.policyRevision()
            );

            assertEquals(

                    configuredPolicy(
                            organizationB,
                            10.0
                    ),

                    snapshot.policy()
            );

            return null;
        });
    }

    // ========================================================
    // Database constraints
    // ========================================================

    @Test
    void rejectsIncompleteConfigurationAtDatabaseBoundary() {

        assertSqlState("23514", () ->

                inTenant(contextA, () ->

                        jdbcTemplate.update("""
                                INSERT INTO
                                    public.travel_estimation_policies (

                                    organization_id,

                                    minimum_effective_speed_mps
                                )

                                VALUES (?, 10.0)
                                """,

                                organizationA
                        )
                )
        );
    }

    @Test
    void rejectsInvalidRoadDistanceMultiplier() {

        assertSqlState("23514", () ->

                inTenant(contextA, () ->

                        jdbcTemplate.update("""
                                INSERT INTO
                                    public.travel_estimation_policies (

                                    organization_id,

                                    minimum_effective_speed_mps,

                                    maximum_effective_speed_mps,

                                    minimum_road_distance_multiplier,

                                    maximum_road_distance_multiplier
                                )

                                VALUES (?, 10.0, 20.0, 0.5, 1.5)
                                """,

                                organizationA
                        )
                )
        );
    }

    @Test
    void rejectsNonFiniteSpeedAtDatabaseBoundary() {

        assertSqlState("23514", () ->

                inTenant(contextA, () ->

                        jdbcTemplate.update("""
                                INSERT INTO
                                    public.travel_estimation_policies (

                                    organization_id,

                                    minimum_effective_speed_mps,

                                    maximum_effective_speed_mps,

                                    minimum_road_distance_multiplier,

                                    maximum_road_distance_multiplier
                                )

                                VALUES (

                                    ?,
                                    10.0,
                                    'Infinity'::DOUBLE PRECISION,
                                    1.1,
                                    1.5
                                )
                                """,

                                organizationA
                        )
                )
        );
    }

    // ========================================================
    // Runtime privilege restrictions
    // ========================================================

    @Test
    void runtimeCannotDeletePolicy() {

        createPolicy(contextA, organizationA);

        assertSqlState("42501", () ->

                inTenant(contextA, () ->

                        jdbcTemplate.update("""
                                DELETE FROM
                                    public.travel_estimation_policies

                                WHERE organization_id = ?
                                """,

                                organizationA
                        )
                )
        );

        assertEquals(
                1,
                count(organizationA)
        );
    }

    @Test
    void runtimeDoesNotHaveTruncatePrivilege() {

        assertEquals(

                Boolean.FALSE,

                jdbcTemplate.queryForObject("""
                        SELECT has_table_privilege(

                            current_user,

                            'public.travel_estimation_policies',

                            'TRUNCATE'
                        )
                        """,

                        Boolean.class
                )
        );
    }

    // ========================================================
    // Test fixtures
    // ========================================================

    private static TravelEstimationPolicy configuredPolicy(

            UUID organizationId,

            double minimumSpeed

    ) {

        return new TravelEstimationPolicy(

                organizationId,

                Optional.of(

                        new TravelEstimationPolicy.Parameters(

                                minimumSpeed,

                                20.0,

                                1.1,

                                1.6
                        )
                )
        );
    }

    private void createPolicy(

            TenantContext context,

            UUID organizationId

    ) {

        inTenant(context, () ->

                repository.save(

                        organizationId,

                        configuredPolicy(
                                organizationId,
                                10.0
                        ),

                        0L

                ).orElseThrow()
        );
    }

    private int count(UUID organizationId) {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)

                FROM public.travel_estimation_policies

                WHERE organization_id = ?
                """,

                Integer.class,

                organizationId
        );
    }

    private void deleteFixtures(UUID organizationId) {

        if (organizationId == null) {

            return;
        }

        adminJdbc.update("""
                DELETE FROM public.travel_estimation_policies

                WHERE organization_id = ?
                """,

                organizationId
        );

        OrganizationTestFixture.deleteOperationalFixtures(

                adminJdbc,

                organizationId
        );
    }

    private TenantContext createContext(UUID organizationId) {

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

            var transaction =
                    new TransactionTemplate(
                            transactionManager
                    );

            return transaction.execute(
                    status -> operation.get()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    private void assertSqlState(

            String expectedState,

            Runnable operation

    ) {

        var failure = assertThrows(

                DataAccessException.class,

                operation::run
        );

        Throwable cause = failure;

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

        fail("Expected SQL state " + expectedState, failure);
    }
}