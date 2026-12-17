package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;
import com.charron.api.location.application.OperationalLocationRepository;
import com.charron.api.location.application.OperationalLocationService;
import com.charron.api.location.domain.CoordinateSource;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.domain.OperationalLocation;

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
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.List;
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
class RuntimeSecurityLocationRlsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private OperationalLocationRepository locationRepository;

    @Autowired
    private OperationalLocationService locationService;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;
    private UUID organizationB;

    private UUID locationA;
    private UUID locationB;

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

        locationA = UUID.randomUUID();
        locationB = UUID.randomUUID();

        contextA = createContext(organizationA);
        contextB = createContext(organizationB);

        insertLocation(
                adminJdbc,
                locationA,
                organizationA,
                39.75,
                -104.95
        );

        insertLocation(
                adminJdbc,
                locationB,
                organizationB,
                38.85,
                -104.80
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbc == null) {
            return;
        }

        try {

            if (organizationA != null) {
                OrganizationTestFixture.deleteOperationalFixtures(
                        adminJdbc,
                        organizationA
                );
            }

        } finally {

            if (organizationB != null) {
                OrganizationTestFixture.deleteOperationalFixtures(
                        adminJdbc,
                        organizationB
                );
            }
        }
    }

    // ========================================================
    // Read isolation
    // ========================================================

    @Test
    void eachOrganizationSeesOnlyItsOwnLocations() {

        assertEquals(
                List.of(locationA),
                inTenant(contextA, this::visibleLocations)
        );

        assertEquals(
                List.of(locationB),
                inTenant(contextB, this::visibleLocations)
        );
    }

    @Test
    void missingContextReturnsNoLocations() {

        assertTrue(
                inTransaction(this::visibleLocations).isEmpty()
        );
    }

    // ========================================================
    // Insert isolation
    // ========================================================

    @Test
    void sameOrganizationInsertSucceeds() {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                40.58,
                                -105.08
                        )
                )
        );

        assertEquals(1, countLocation(adminJdbc, id));

        assertEquals(
                0,
                inTenant(
                        contextB,
                        () -> countLocation(jdbcTemplate, id)
                )
        );
    }

    @Test
    void crossOrganizationInsertIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationB,
                                39.75,
                                -104.95
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    @Test
    void missingContextRejectsInsert() {

        UUID id = UUID.randomUUID();

        assertSqlState("42501", () ->
                inTransaction(
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                39.75,
                                -104.95
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    // ========================================================
    // Update isolation
    // ========================================================

    @Test
    void sameOrganizationUpdateSucceeds() {

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.operational_locations
                                SET name = ?
                                WHERE id = ?
                                """,
                                "Updated Warehouse",
                                locationA
                        )
                )
        );

        assertEquals(
                "Updated Warehouse",
                adminJdbc.queryForObject("""
                        SELECT name
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        String.class,
                        locationA
                )
        );
    }

    @Test
    void crossOrganizationUpdateAffectsNoRows() {

        assertEquals(
                0,
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.operational_locations
                                SET name = 'Unauthorized Update'
                                WHERE id = ?
                                """,
                                locationB
                        )
                )
        );

        assertEquals(
                "Test Location " + locationB,
                adminJdbc.queryForObject("""
                        SELECT name
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        String.class,
                        locationB
                )
        );
    }

    // ========================================================
    // Delete isolation
    // ========================================================

    @Test
    void sameOrganizationDeleteSucceeds() {

        assertEquals(
                1,
                inTenant(
                        contextA,
                        () -> deleteLocation(locationA)
                )
        );

        assertEquals(0, countLocation(adminJdbc, locationA));
        assertEquals(1, countLocation(adminJdbc, locationB));
    }

    @Test
    void crossOrganizationDeleteAffectsNoRows() {

        assertEquals(
                0,
                inTenant(
                        contextA,
                        () -> deleteLocation(locationB)
                )
        );

        assertEquals(1, countLocation(adminJdbc, locationB));
    }

    // ========================================================
    // Ownership and geographic integrity
    // ========================================================

    @Test
    void locationOwnershipCannotBeReassigned() {

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                UPDATE public.operational_locations
                                SET organization_id = ?
                                WHERE id = ?
                                """,
                                organizationB,
                                locationA
                        )
                )
        );

        assertEquals(
                organizationA,
                adminJdbc.queryForObject("""
                        SELECT organization_id
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        UUID.class,
                        locationA
                )
        );
    }

    @Test
    void invalidLatitudeIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                91.0,
                                -104.95
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    @Test
    void invalidLongitudeIsRejected() {

        UUID id = UUID.randomUUID();

        assertSqlState("23514", () ->
                inTenant(
                        contextA,
                        () -> insertLocation(
                                jdbcTemplate,
                                id,
                                organizationA,
                                39.75,
                                -181.0
                        )
                )
        );

        assertEquals(0, countLocation(adminJdbc, id));
    }

    // ========================================================
    // Shared reference protection
    // ========================================================

    @Test
    void runtimeCannotInsertGeographicReference() {

        assertSqlState("42501", () ->
                inTenant(
                        contextA,
                        () -> jdbcTemplate.update("""
                                INSERT INTO
                                    public.geographic_reference_locations (
                                        id,
                                        name,
                                        country_code,
                                        latitude,
                                        longitude,
                                        source_system,
                                        source_reference
                                    )
                                VALUES (?, ?, ?, ?, ?, ?, ?)
                                """,
                                UUID.randomUUID(),
                                "Unauthorized Reference",
                                "US",
                                39.75,
                                -104.95,
                                "TEST",
                                UUID.randomUUID().toString()
                        )
                )
        );
    }

    // ========================================================
    // Context switching
    // ========================================================

    @Test
    void sequentialTenantTransactionsRemainIsolated() {

        assertEquals(
                List.of(locationA),
                inTenant(contextA, this::visibleLocations)
        );

        assertEquals(
                List.of(locationB),
                inTenant(contextB, this::visibleLocations)
        );

        assertTrue(
                inTransaction(this::visibleLocations).isEmpty()
        );

        assertEquals(
                List.of(locationA),
                inTenant(contextA, this::visibleLocations)
        );
    }

    // ========================================================
    // Operational location application integration
    // ========================================================

    @Test
    void serviceRegistersAndRetrievesCompleteLocation() {

        OperationalLocation location = withTenantContext(
                contextA,
                () -> registerThroughService(
                        organizationA,
                        "Denver Distribution Center"
                )
        );

        assertNotNull(location.id());
        assertEquals(organizationA, location.organizationId());
        assertNull(location.geographicReferenceId());

        assertEquals(
                "Denver Distribution Center",
                location.name()
        );

        assertEquals(
                LocationType.DISTRIBUTION_CENTER,
                location.locationType()
        );

        assertEquals(
                "100 Example Street",
                location.streetAddress()
        );

        assertEquals("Building A", location.streetAddressLine2());
        assertEquals("Denver", location.city());
        assertEquals("CO", location.stateProvince());
        assertEquals("80201", location.postalCode());
        assertEquals("US", location.countryCode());

        assertEquals(
                new GeographicCoordinates(39.7392, -104.9903),
                location.coordinates()
        );

        assertEquals(
                CoordinateSource.USER_PROVIDED,
                location.coordinateSource()
        );

        assertNotNull(location.createdAt());

        assertEquals(
                location.createdAt(),
                location.updatedAt()
        );

        // Verify physical persistence independently.

        assertEquals(
                1,
                countLocation(adminJdbc, location.id())
        );

        assertEquals(
                organizationA,
                adminJdbc.queryForObject("""
                        SELECT organization_id
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        UUID.class,
                        location.id()
                )
        );

        // Retrieve through a separate service transaction.

        OperationalLocation retrieved = withTenantContext(
                contextA,
                () -> locationService.findById(
                        organizationA,
                        location.id()
                )
        );

        assertEquals(location, retrieved);
    }

    @Test
    void serviceSupportsLocationsWithoutConventionalAddresses() {

        OperationalLocation location = withTenantContext(
                contextA,
                () -> locationService.register(
                        organizationA,
                        "Remote Staging Area",
                        LocationType.STAGING_AREA,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "US",
                        new GeographicCoordinates(39.75, -104.95)
                )
        );

        assertNull(location.streetAddress());
        assertNull(location.streetAddressLine2());
        assertNull(location.city());
        assertNull(location.stateProvince());
        assertNull(location.postalCode());
        assertNull(location.geographicReferenceId());

        assertEquals(
                CoordinateSource.USER_PROVIDED,
                location.coordinateSource()
        );

        assertEquals(
                location,
                withTenantContext(
                        contextA,
                        () -> locationService.findById(
                                organizationA,
                                location.id()
                        )
                )
        );
    }

    @Test
    void serviceReturnsDeterministicBoundedPages() {

        OperationalLocation first = withTenantContext(
                contextA,
                () -> registerThroughService(
                        organizationA,
                        "Alpha Location"
                )
        );

        OperationalLocation second = withTenantContext(
                contextA,
                () -> registerThroughService(
                        organizationA,
                        "Alpha Location"
                )
        );

        OperationalLocation third = withTenantContext(
                contextA,
                () -> registerThroughService(
                        organizationA,
                        "Beta Location"
                )
        );

        // PostgreSQL orders UUID values by their unsigned bytes.
        // Canonical UUID strings provide equivalent ordering here.

        List<UUID> alphaOrder = List.of(
                        first.id(),
                        second.id()
                )
                .stream()
                .sorted(
                        java.util.Comparator.comparing(
                                UUID::toString
                        )
                )
                .toList();

        List<UUID> expected = List.of(
                alphaOrder.get(0),
                alphaOrder.get(1),
                third.id(),
                locationA
        );

        List<UUID> retrieved = withTenantContext(
                contextA,
                () -> locationService.findPage(
                                organizationA,
                                100,
                                0L
                        )
                        .stream()
                        .map(OperationalLocation::id)
                        .toList()
        );

        assertEquals(expected, retrieved);

        for (int offset = 0; offset < expected.size(); offset++) {

            final long pageOffset = offset;

            List<OperationalLocation> page = withTenantContext(
                    contextA,
                    () -> locationService.findPage(
                            organizationA,
                            1,
                            pageOffset
                    )
            );

            assertEquals(1, page.size());

            assertEquals(
                    expected.get(offset),
                    page.getFirst().id()
            );
        }

        assertTrue(
                withTenantContext(
                        contextA,
                        () -> locationService.findPage(
                                organizationA,
                                100,
                                expected.size()
                        )
                ).isEmpty()
        );
    }

    @Test
    void serviceAndRepositoryCannotReadAnotherOrganizationsLocations() {

        withTenantContext(contextA, () -> {

            assertThrows(
                    NoSuchElementException.class,
                    () -> locationService.findById(
                            organizationA,
                            locationB
                    )
            );

            assertThrows(
                    NoSuchElementException.class,
                    () -> locationService.findById(
                            organizationB,
                            locationB
                    )
            );

            assertTrue(
                    locationService.findPage(
                            organizationB,
                            100,
                            0L
                    ).isEmpty()
            );

            assertTrue(
                    inTransaction(
                            () -> locationRepository.findById(
                                    organizationB,
                                    locationB
                            )
                    ).isEmpty()
            );

            return null;
        });

        assertEquals(
                1,
                countLocation(adminJdbc, locationB)
        );
    }

    @Test
    void serviceRejectsRegistrationForAnotherOrganization() {

        String name = "Unauthorized Location " + UUID.randomUUID();

        assertSqlState(
                "42501",
                () -> withTenantContext(
                        contextA,
                        () -> registerThroughService(
                                organizationB,
                                name
                        )
                )
        );

        assertEquals(
                0,
                countLocationsByName(
                        organizationB,
                        name
                )
        );
    }

    @Test
    void repositoryRejectsMismatchedOrganizationIdentity() {

        OperationalLocation location =
                newOperationalLocation(organizationB);

        assertThrows(
                IllegalArgumentException.class,
                () -> inTenant(
                        contextA,
                        () -> {

                            locationRepository.insert(
                                    organizationA,
                                    location
                            );

                            return null;
                        }
                )
        );

        assertEquals(
                0,
                countLocation(adminJdbc, location.id())
        );
    }

    @Test
    void repositoryInsertionRequiresActiveTransaction() {

        OperationalLocation location =
                newOperationalLocation(organizationA);

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        assertThrows(
                IllegalTransactionStateException.class,
                () -> withTenantContext(
                        contextA,
                        () -> {

                            locationRepository.insert(
                                    organizationA,
                                    location
                            );

                            return null;
                        }
                )
        );

        assertEquals(
                0,
                countLocation(adminJdbc, location.id())
        );
    }

    @Test
    void serviceRegistrationRollsBackWithEnclosingTransaction() {

        String name = "Rollback Location " + UUID.randomUUID();

        var registeredId =
                new java.util.concurrent.atomic.AtomicReference<UUID>();

        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> inTenant(
                        contextA,
                        () -> {

                            OperationalLocation location =
                                    registerThroughService(
                                            organizationA,
                                            name
                                    );

                            registeredId.set(location.id());

                            assertEquals(
                                    1,
                                    countLocation(
                                            jdbcTemplate,
                                            location.id()
                                    )
                            );

                            throw new IllegalStateException(
                                    "Intentional transaction rollback"
                            );
                        }
                )
        );

        assertEquals(
                "Intentional transaction rollback",
                failure.getMessage()
        );

        assertNotNull(registeredId.get());

        assertEquals(
                0,
                countLocation(
                        adminJdbc,
                        registeredId.get()
                )
        );

        assertEquals(
                0,
                countLocationsByName(
                        organizationA,
                        name
                )
        );
    }

    // ========================================================
    // Operational location application fixtures
    // ========================================================

    private OperationalLocation registerThroughService(
            UUID organizationId,
            String name
    ) {

        return locationService.register(
                organizationId,
                name,
                LocationType.DISTRIBUTION_CENTER,
                "100 Example Street",
                "Building A",
                "Denver",
                "CO",
                "80201",
                "US",
                new GeographicCoordinates(
                        39.7392,
                        -104.9903
                )
        );
    }

    private OperationalLocation newOperationalLocation(
            UUID organizationId
    ) {

        Instant now = Instant.now();

        return new OperationalLocation(
                UUID.randomUUID(),
                organizationId,
                null,
                "Repository Location",
                LocationType.STAGING_AREA,
                null,
                null,
                null,
                null,
                null,
                "US",
                new GeographicCoordinates(39.75, -104.95),
                CoordinateSource.USER_PROVIDED,
                now,
                now
        );
    }

    private int countLocationsByName(
            UUID organizationId,
            String name
    ) {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.operational_locations
                WHERE organization_id = ?
                  AND name = ?
                """,
                Integer.class,
                organizationId,
                name
        );
    }

    private <T> T withTenantContext(
            TenantContext context,
            Supplier<T> operation
    ) {

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        TenantContextHolder.establish(context);

        try {

            return operation.get();

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Transaction helpers
    // ========================================================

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

    // ========================================================
    // Database helpers
    // ========================================================

    private int insertLocation(
            JdbcTemplate template,
            UUID id,
            UUID organizationId,
            double latitude,
            double longitude
    ) {

        return template.update("""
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
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                organizationId,
                "Test Location " + id,
                "WAREHOUSE",
                "US",
                latitude,
                longitude,
                "SYNTHETIC"
        );
    }

    private List<UUID> visibleLocations() {

        return jdbcTemplate.queryForList("""
                SELECT id
                FROM public.operational_locations
                ORDER BY id
                """,
                UUID.class
        );
    }

    private int countLocation(
            JdbcTemplate template,
            UUID id
    ) {

        return template.queryForObject("""
                SELECT COUNT(*)
                FROM public.operational_locations
                WHERE id = ?
                """,
                Integer.class,
                id
        );
    }

    private int deleteLocation(UUID id) {

        return jdbcTemplate.update("""
                DELETE FROM public.operational_locations
                WHERE id = ?
                """,
                id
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