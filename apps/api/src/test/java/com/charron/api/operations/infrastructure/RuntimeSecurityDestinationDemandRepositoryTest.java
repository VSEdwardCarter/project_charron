package com.charron.api.operations.infrastructure;

import com.charron.api.operations.application.DestinationDemandRepository;
import com.charron.api.operations.domain.DestinationDemand;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
class RuntimeSecurityDestinationDemandRepositoryTest {

    private static final Instant WINDOW_START =
            Instant.parse("2027-01-10T00:00:00Z");

    private static final Instant WINDOW_END =
            Instant.parse("2027-01-11T00:00:00Z");

    @Autowired
    private DestinationDemandRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;
    private UUID organizationB;

    private UUID originA;
    private UUID destinationA;

    private UUID originB;
    private UUID destinationB;

    private TenantContext contextA;
    private TenantContext contextB;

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

        contextA = createContext(organizationA);
        contextB = createContext(organizationB);

        originA = createLocation(
                organizationA,
                "Distribution Center A",
                LocationType.DISTRIBUTION_CENTER,
                39.75,
                -104.95
        );

        destinationA = createLocation(
                organizationA,
                "Customer A",
                LocationType.CUSTOMER_SITE,
                39.80,
                -105.05
        );

        originB = createLocation(
                organizationB,
                "Distribution Center B",
                LocationType.DISTRIBUTION_CENTER,
                38.85,
                -104.80
        );

        destinationB = createLocation(
                organizationB,
                "Customer B",
                LocationType.CUSTOMER_SITE,
                38.90,
                -104.85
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

                OrganizationTestFixture
                        .deleteOperationalFixtures(
                                adminJdbc,
                                organizationA
                        );
            }

        } finally {

            if (organizationB != null) {

                OrganizationTestFixture
                        .deleteOperationalFixtures(
                                adminJdbc,
                                organizationB
                        );
            }
        }
    }

    // ========================================================
    // Demand aggregation
    // ========================================================

    @Test
    void multipleShipmentsAggregateByDestination() {

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START.plusSeconds(3600),
                WINDOW_START.plusSeconds(7200),
                "PENDING"
        );

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START.plusSeconds(10800),
                WINDOW_START.plusSeconds(14400),
                "PENDING"
        );

        List<DestinationDemand> results =
                demand(contextA, organizationA);

        assertEquals(2, results.size());

        DestinationDemand destination =
                findLocation(results, destinationA);

        assertEquals(2L, destination.shipmentCount());

        assertEquals(
                "Customer A",
                destination.name()
        );

        assertEquals(
                LocationType.CUSTOMER_SITE,
                destination.locationType()
        );

        assertEquals(
                new GeographicCoordinates(
                        39.80,
                        -105.05
                ),
                destination.coordinates()
        );

        assertEquals(
                0L,
                findLocation(
                        results,
                        originA
                ).shipmentCount()
        );
    }

    @Test
    void inboundAndOutboundDemandRemainBalanced() {

        UUID secondaryDestination = createLocation(
                organizationA,
                "Customer C",
                LocationType.CUSTOMER_SITE,
                38.8339,
                -104.8214
        );

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        insertShipment(
                organizationA,
                originA,
                secondaryDestination,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        insertShipment(
                organizationA,
                destinationA,
                secondaryDestination,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        // Cancelled shipment must not contribute.

        insertShipment(
                organizationA,
                secondaryDestination,
                originA,
                WINDOW_START,
                WINDOW_END,
                "CANCELLED"
        );

        // Adjacent delivery window must not contribute.

        insertShipment(
                organizationA,
                secondaryDestination,
                originA,
                WINDOW_END,
                WINDOW_END.plusSeconds(3600),
                "PENDING"
        );

        // Another organization's demand must remain isolated.

        insertShipment(
                organizationB,
                originB,
                destinationB,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        List<DestinationDemand> results =
                demand(contextA, organizationA);

        assertEquals(3, results.size());

        DestinationDemand origin =
                findLocation(results, originA);

        DestinationDemand intermediate =
                findLocation(results, destinationA);

        DestinationDemand destination =
                findLocation(results, secondaryDestination);

        assertEquals(0L, origin.shipmentCount());
        assertEquals(2L, origin.outboundShipmentCount());

        assertEquals(1L, intermediate.shipmentCount());
        assertEquals(
                1L,
                intermediate.outboundShipmentCount()
        );

        assertEquals(2L, destination.shipmentCount());
        assertEquals(
                0L,
                destination.outboundShipmentCount()
        );

        assertEquals(
                3L,
                results.stream()
                        .mapToLong(
                                DestinationDemand::shipmentCount
                        )
                        .sum()
        );

        assertEquals(
                3L,
                results.stream()
                        .mapToLong(
                                DestinationDemand::outboundShipmentCount
                        )
                        .sum()
        );
    }

    @Test
    void cancelledShipmentsDoNotContributeToDemand() {

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START,
                WINDOW_END,
                "CANCELLED"
        );

        List<DestinationDemand> results =
                demand(contextA, organizationA);

        assertEquals(
                1L,
                findLocation(
                        results,
                        destinationA
                ).shipmentCount()
        );
    }

    // ========================================================
    // Delivery-window filtering
    // ========================================================

    @Test
    void overlappingDeliveryWindowsContributeToDemand() {

        // Starts before the requested window.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START.minusSeconds(3600),
                WINDOW_START.plusSeconds(3600),
                "PENDING"
        );

        // Entirely contained within the window.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START.plusSeconds(7200),
                WINDOW_START.plusSeconds(10800),
                "PENDING"
        );

        // Ends after the requested window.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_END.minusSeconds(3600),
                WINDOW_END.plusSeconds(3600),
                "PENDING"
        );

        // Contains the entire requested window.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START.minusSeconds(3600),
                WINDOW_END.plusSeconds(3600),
                "PENDING"
        );

        assertEquals(
                4L,
                findLocation(
                        demand(contextA, organizationA),
                        destinationA
                ).shipmentCount()
        );
    }

    @Test
    void adjacentAndNonoverlappingWindowsAreExcluded() {

        // Ends exactly at the requested start.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START.minusSeconds(3600),
                WINDOW_START,
                "PENDING"
        );

        // Begins exactly at the requested end.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_END,
                WINDOW_END.plusSeconds(3600),
                "PENDING"
        );

        // Entirely outside the requested window.
        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_END.plusSeconds(7200),
                WINDOW_END.plusSeconds(10800),
                "PENDING"
        );

        assertEquals(
                0L,
                findLocation(
                        demand(contextA, organizationA),
                        destinationA
                ).shipmentCount()
        );
    }

    // ========================================================
    // Location visibility
    // ========================================================

    @Test
    void locationsRemainVisibleWithoutDemand() {

        List<DestinationDemand> results =
                demand(contextA, organizationA);

        assertEquals(2, results.size());

        assertTrue(
                results.stream()
                        .allMatch(
                                location ->
                                        location.shipmentCount() == 0L
                                        && location.outboundShipmentCount() == 0L
                        )
        );

        assertEquals(
                LocationType.DISTRIBUTION_CENTER,
                findLocation(
                        results,
                        originA
                ).locationType()
        );
    }

    @Test
    void organizationWithoutLocationsReturnsEmptyResults() {

        UUID emptyOrganization =
                OrganizationTestFixture.create(adminJdbc);

        try {

            assertTrue(
                    demand(
                            createContext(emptyOrganization),
                            emptyOrganization
                    ).isEmpty()
            );

        } finally {

            OrganizationTestFixture
                    .deleteOperationalFixtures(
                            adminJdbc,
                            emptyOrganization
                    );
        }
    }

    // ========================================================
    // Tenant isolation
    // ========================================================

    @Test
    void eachOrganizationSeesOnlyItsOwnDemand() {

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        insertShipment(
                organizationB,
                originB,
                destinationB,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        insertShipment(
                organizationB,
                originB,
                destinationB,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        List<DestinationDemand> resultsA =
                demand(contextA, organizationA);

        List<DestinationDemand> resultsB =
                demand(contextB, organizationB);

        assertEquals(
                Set.of(originA, destinationA),
                Set.copyOf(
                        resultsA.stream()
                                .map(
                                        DestinationDemand::locationId
                                )
                                .toList()
                )
        );

        assertEquals(
                Set.of(originB, destinationB),
                Set.copyOf(
                        resultsB.stream()
                                .map(
                                        DestinationDemand::locationId
                                )
                                .toList()
                )
        );

        assertEquals(
                1L,
                findLocation(
                        resultsA,
                        destinationA
                ).shipmentCount()
        );

        assertEquals(
                2L,
                findLocation(
                        resultsB,
                        destinationB
                ).shipmentCount()
        );
    }

    @Test
    void crossOrganizationRepositoryQueryReturnsNoData() {

        insertShipment(
                organizationB,
                originB,
                destinationB,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        assertTrue(
                demand(
                        contextA,
                        organizationB
                ).isEmpty()
        );
    }

    @Test
    void missingTenantContextReturnsNoData() {

        insertShipment(
                organizationA,
                originA,
                destinationA,
                WINDOW_START,
                WINDOW_END,
                "PENDING"
        );

        assertTrue(
                inTransaction(() ->
                        repository.findPendingDemand(
                                organizationA,
                                WINDOW_START,
                                WINDOW_END
                        )
                ).isEmpty()
        );
    }

    // ========================================================
    // Input validation
    // ========================================================

    @Test
    void invalidTimeRangesAreRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> inTenant(contextA, () ->
                        repository.findPendingDemand(
                                organizationA,
                                WINDOW_END,
                                WINDOW_START
                        )
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> inTenant(contextA, () ->
                        repository.findPendingDemand(
                                organizationA,
                                WINDOW_START,
                                WINDOW_START
                        )
                )
        );
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    private UUID createLocation(
            UUID organizationId,
            String name,
            LocationType type,
            double latitude,
            double longitude
    ) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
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
                        VALUES (?, ?, ?, ?, 'US', ?, ?, 'SYNTHETIC')
                        """,
                        id,
                        organizationId,
                        name,
                        type.name(),
                        latitude,
                        longitude
                )
        );

        return id;
    }

    private void insertShipment(
            UUID organizationId,
            UUID originId,
            UUID destinationId,
            Instant deliveryStart,
            Instant deliveryEnd,
            String status
    ) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                adminJdbc.update("""
                        INSERT INTO public.shipments (
                            id,
                            organization_id,
                            reference,
                            origin_location_id,
                            destination_location_id,
                            available_for_pickup_at,
                            delivery_window_start,
                            delivery_window_end,
                            status
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        id,
                        organizationId,
                        "DEMAND-" + id,
                        originId,
                        destinationId,
                        utc(deliveryStart.minusSeconds(3600)),
                        utc(deliveryStart),
                        utc(deliveryEnd),
                        status
                )
        );
    }

    private OffsetDateTime utc(Instant instant) {

        return OffsetDateTime.ofInstant(
                instant,
                ZoneOffset.UTC
        );
    }

    private DestinationDemand findLocation(
            List<DestinationDemand> results,
            UUID locationId
    ) {

        return results.stream()
                .filter(
                        location ->
                                location.locationId()
                                        .equals(locationId)
                )
                .findFirst()
                .orElseThrow(
                        () -> new AssertionError(
                                "Expected location missing: "
                                        + locationId
                        )
                );
    }

    // ========================================================
    // Tenant transaction helpers
    // ========================================================

    private TenantContext createContext(UUID organizationId) {

        return new TenantContext(
                UUID.randomUUID(),
                organizationId,
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );
    }

    private List<DestinationDemand> demand(
            TenantContext context,
            UUID organizationId
    ) {

        return inTenant(context, () ->
                repository.findPendingDemand(
                        organizationId,
                        WINDOW_START,
                        WINDOW_END
                )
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
}