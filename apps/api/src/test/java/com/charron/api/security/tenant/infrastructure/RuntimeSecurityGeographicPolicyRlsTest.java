package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;
import com.charron.api.shipment.application.GeographicCompatibilityPolicyRepository;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicy;
import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;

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
import java.util.OptionalDouble;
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
class RuntimeSecurityGeographicPolicyRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GeographicCompatibilityPolicyRepository policyRepository;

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

    @Test
    void runtimeCanCreateUnconfiguredPolicy() {

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    insertPolicy(jdbcTemplate, organizationA)
            );

            assertEquals(
                    1L,
                    revision(jdbcTemplate, organizationA)
            );

            Integer configuredCriteria =
                    jdbcTemplate.queryForObject("""
                            SELECT num_nonnulls(
                                maximum_additional_distance_meters,
                                maximum_relative_distance_increase_fraction,
                                minimum_consolidation_distance_reduction_meters,
                                maximum_empty_transfer_distance_meters
                            )
                            FROM public.geographic_compatibility_policies
                            WHERE organization_id = ?
                            """,
                            Integer.class,
                            organizationA
                    );

            assertEquals(0, configuredCriteria);

            return null;
        });
    }

    @Test
    void onlyOnePolicyPerOrganizationIsPermitted() {

        insertPolicy(adminJdbc, organizationA);

        assertSqlState("23505", () ->
                inTenant(contextA, () ->
                        insertPolicy(jdbcTemplate, organizationA)
                )
        );
    }

    @Test
    void organizationsCanReadOnlyTheirOwnPolicy() {

        insertPolicy(adminJdbc, organizationA);
        insertPolicy(adminJdbc, organizationB);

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
    void missingTenantContextCannotReadPolicy() {

        insertPolicy(adminJdbc, organizationA);

        inTransaction(() -> {

            assertEquals(
                    0,
                    count(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void crossOrganizationInsertIsRejected() {

        assertSqlState("42501", () ->
                inTenant(contextA, () ->
                        insertPolicy(jdbcTemplate, organizationB)
                )
        );

        assertEquals(
                0,
                count(adminJdbc, organizationB)
        );
    }

    @Test
    void missingTenantContextRejectsInsert() {

        assertSqlState("42501", () ->
                inTransaction(() ->
                        insertPolicy(jdbcTemplate, organizationA)
                )
        );
    }

    @Test
    void crossOrganizationUpdateAffectsNoRows() {

        insertPolicy(adminJdbc, organizationB);

        inTenant(contextA, () -> {

            assertEquals(
                    0,
                    jdbcTemplate.update("""
                            UPDATE public.geographic_compatibility_policies
                            SET maximum_additional_distance_meters = 1000
                            WHERE organization_id = ?
                            """,
                            organizationB
                    )
            );

            return null;
        });

        assertEquals(
                1L,
                revision(adminJdbc, organizationB)
        );
    }

    @Test
    void organizationalOwnershipCannotBeReassigned() {

        insertPolicy(adminJdbc, organizationA);

        assertSqlState("23514", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.geographic_compatibility_policies
                                SET organization_id = ?
                                WHERE organization_id = ?
                                """,
                                organizationB,
                                organizationA
                        )
                )
        );
    }

    @Test
    void runtimeCannotDeleteItsOwnPolicy() {

        insertPolicy(adminJdbc, organizationA);

        assertSqlState("42501", () ->
                inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                DELETE FROM public.geographic_compatibility_policies
                                WHERE organization_id = ?
                                """,
                                organizationA
                        )
                )
        );

        assertEquals(
                1,
                count(adminJdbc, organizationA)
        );
    }

    @Test
    void runtimeHasOnlyExpectedPolicyTablePrivileges() {

        assertPrivilege("SELECT", true);
        assertPrivilege("INSERT", true);
        assertPrivilege("UPDATE", true);
        assertPrivilege("DELETE", false);
        assertPrivilege("TRUNCATE", false);
    }

    @Test
    void invalidCriteriaAreRejectedByDatabase() {

        insertPolicy(adminJdbc, organizationA);

        String[] columns = {
                "maximum_additional_distance_meters",
                "maximum_relative_distance_increase_fraction",
                "minimum_consolidation_distance_reduction_meters",
                "maximum_empty_transfer_distance_meters"
        };

        double[] invalidValues = {
                -1.0,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        };

        for (String column : columns) {

            for (double invalid : invalidValues) {

                assertSqlState("23514", () ->
                        inTenant(contextA, () ->
                                jdbcTemplate.update(
                                        """
                                        UPDATE public.geographic_compatibility_policies
                                        SET %s = ?
                                        WHERE organization_id = ?
                                        """.formatted(column),
                                        invalid,
                                        organizationA
                                )
                        )
                );
            }
        }

        assertEquals(
                1L,
                revision(adminJdbc, organizationA)
        );
    }

    @Test
    void insertionAssignsAuthoritativeInitialRevision() {

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            INSERT INTO public.geographic_compatibility_policies (
                                organization_id,
                                policy_revision
                            )
                            VALUES (?, 100)
                            """,
                            organizationA
                    )
            );

            assertEquals(
                    1L,
                    revision(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void meaningfulChangesAdvanceRevision() {

        insertPolicy(adminJdbc, organizationA);

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.geographic_compatibility_policies
                            SET maximum_additional_distance_meters = 5000
                            WHERE organization_id = ?
                            """,
                            organizationA
                    )
            );

            assertEquals(
                    2L,
                    revision(jdbcTemplate, organizationA)
            );

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.geographic_compatibility_policies
                            SET maximum_additional_distance_meters = NULL
                            WHERE organization_id = ?
                            """,
                            organizationA
                    )
            );

            assertEquals(
                    3L,
                    revision(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void noOpUpdatesPreserveRevision() {

        insertPolicy(adminJdbc, organizationA);

        inTenant(contextA, () -> {

            assertEquals(
                    1,
                    jdbcTemplate.update("""
                            UPDATE public.geographic_compatibility_policies
                            SET maximum_additional_distance_meters = NULL
                            WHERE organization_id = ?
                            """,
                            organizationA
                    )
            );

            assertEquals(
                    1L,
                    revision(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    @Test
    void manualRevisionManipulationDoesNotChangeRevision() {

        insertPolicy(adminJdbc, organizationA);

        inTenant(contextA, () -> {

            jdbcTemplate.update("""
                    UPDATE public.geographic_compatibility_policies
                    SET policy_revision = 999
                    WHERE organization_id = ?
                    """,
                    organizationA
            );

            assertEquals(
                    1L,
                    revision(jdbcTemplate, organizationA)
            );

            return null;
        });
    }

    // ========================================================
    // JDBC repository contract
    // ========================================================

    @Test
    void repositoryCreatesAndRetrievesPolicy() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationA);

        inTenant(contextA, () -> {

            assertTrue(
                    policyRepository.findByOrganizationId(
                            organizationA
                    ).isEmpty()
            );

            GeographicCompatibilityPolicySnapshot saved =
                    policyRepository.save(
                            organizationA,
                            policy,
                            0L
                    ).orElseThrow();

            assertEquals(policy, saved.policy());

            assertEquals(1L, saved.policyRevision());

            assertTrue(saved.isPersisted());

            assertEquals(
                    saved,
                    policyRepository.findByOrganizationId(
                            organizationA
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryRejectsDuplicateInitialCreation() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationA);

        inTenant(contextA, () -> {

            assertTrue(
                    policyRepository.save(
                            organizationA,
                            policy,
                            0L
                    ).isPresent()
            );

            assertTrue(
                    policyRepository.save(
                            organizationA,
                            policy,
                            0L
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void repositoryRejectsStalePolicyRevision() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationA);

        GeographicCompatibilityPolicy replacement =
                GeographicCompatibilityPolicy.unconfigured(
                        organizationA
                );

        inTenant(contextA, () -> {

            GeographicCompatibilityPolicySnapshot created =
                    policyRepository.save(
                            organizationA,
                            policy,
                            0L
                    ).orElseThrow();

            GeographicCompatibilityPolicySnapshot modified =
                    policyRepository.save(
                            organizationA,
                            replacement,
                            created.policyRevision()
                    ).orElseThrow();

            assertEquals(
                    2L,
                    modified.policyRevision()
            );

            assertTrue(
                    policyRepository.save(
                            organizationA,
                            policy,
                            created.policyRevision()
                    ).isEmpty()
            );

            assertEquals(
                    modified,
                    policyRepository.findByOrganizationId(
                            organizationA
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryPreservesRevisionForNoOpSave() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationA);

        inTenant(contextA, () -> {

            GeographicCompatibilityPolicySnapshot created =
                    policyRepository.save(
                            organizationA,
                            policy,
                            0L
                    ).orElseThrow();

            GeographicCompatibilityPolicySnapshot unchanged =
                    policyRepository.save(
                            organizationA,
                            policy,
                            created.policyRevision()
                    ).orElseThrow();

            assertEquals(created, unchanged);

            return null;
        });
    }

    @Test
    void repositoryCanClearAllCriteriaWithoutDeletingPolicy() {

        GeographicCompatibilityPolicy policy =
                configuredPolicy(organizationA);

        inTenant(contextA, () -> {

            GeographicCompatibilityPolicySnapshot created =
                    policyRepository.save(
                            organizationA,
                            policy,
                            0L
                    ).orElseThrow();

            GeographicCompatibilityPolicySnapshot cleared =
                    policyRepository.save(
                            organizationA,
                            GeographicCompatibilityPolicy.unconfigured(
                                    organizationA
                            ),
                            created.policyRevision()
                    ).orElseThrow();

            assertTrue(cleared.isPersisted());

            assertFalse(
                    cleared.policy().hasConfiguredCriteria()
            );

            assertEquals(
                    2L,
                    cleared.policyRevision()
            );

            assertEquals(
                    cleared,
                    policyRepository.findByOrganizationId(
                            organizationA
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void repositoryCannotModifyMissingPolicyWithNonzeroRevision() {

        inTenant(contextA, () -> {

            assertTrue(
                    policyRepository.save(
                            organizationA,
                            configuredPolicy(organizationA),
                            1L
                    ).isEmpty()
            );

            assertTrue(
                    policyRepository.findByOrganizationId(
                            organizationA
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void repositoryCannotReadOtherOrganizationsPolicy() {

        inTenant(contextB, () -> {

            policyRepository.save(
                    organizationB,
                    configuredPolicy(organizationB),
                    0L
            ).orElseThrow();

            return null;
        });

        inTenant(contextA, () -> {

            assertTrue(
                    policyRepository.findByOrganizationId(
                            organizationB
                    ).isEmpty()
            );

            assertTrue(
                    policyRepository.save(
                            organizationB,
                            configuredPolicy(organizationB),
                            1L
                    ).isEmpty()
            );

            return null;
        });
    }

    @Test
    void repositoryRejectsMismatchedOrganization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> inTenant(contextA, () ->
                        policyRepository.save(
                                organizationA,
                                configuredPolicy(organizationB),
                                0L
                        )
                )
        );
    }

    @Test
    void repositoryRejectsNegativeExpectedRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> inTenant(contextA, () ->
                        policyRepository.save(
                                organizationA,
                                configuredPolicy(organizationA),
                                -1L
                        )
                )
        );
    }

    @Test
    void repositoryRequiresTransactionForSave() {

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> policyRepository.save(
                            organizationA,
                            configuredPolicy(organizationA),
                            0L
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    private GeographicCompatibilityPolicy configuredPolicy(
            UUID organizationId
    ) {

        return new GeographicCompatibilityPolicy(
                organizationId,
                OptionalDouble.of(5000.0),
                OptionalDouble.of(0.15),
                OptionalDouble.empty(),
                OptionalDouble.of(0.0)
        );
    }

    private int insertPolicy(
            JdbcTemplate template,
            UUID organizationId
    ) {

        return template.update("""
                INSERT INTO public.geographic_compatibility_policies (
                    organization_id
                )
                VALUES (?)
                """,
                organizationId
        );
    }

    private int count(
            JdbcTemplate template,
            UUID organizationId
    ) {

        return template.queryForObject("""
                SELECT COUNT(*)
                FROM public.geographic_compatibility_policies
                WHERE organization_id = ?
                """,
                Integer.class,
                organizationId
        );
    }

    private long revision(
            JdbcTemplate template,
            UUID organizationId
    ) {

        return template.queryForObject("""
                SELECT policy_revision
                FROM public.geographic_compatibility_policies
                WHERE organization_id = ?
                """,
                Long.class,
                organizationId
        );
    }

    private void assertPrivilege(
            String privilege,
            boolean expected
    ) {

        Boolean actual =
                jdbcTemplate.queryForObject("""
                        SELECT has_table_privilege(
                            current_user,
                            'public.geographic_compatibility_policies',
                            ?
                        )
                        """,
                        Boolean.class,
                        privilege
                );

        assertEquals(expected, actual, privilege);
    }

    private void deleteFixtures(UUID organizationId) {

        if (organizationId == null) {
            return;
        }

        adminJdbc.update("""
                DELETE FROM public.geographic_compatibility_policies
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

            return inTransaction(operation);

        } finally {

            TenantContextHolder.clear();
        }
    }

    private <T> T inTransaction(Supplier<T> operation) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        return transaction.execute(
                status -> operation.get()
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
                        sqlException.getSQLState(),
                        sqlException.getMessage()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected underlying SQLException", exception);
    }
}