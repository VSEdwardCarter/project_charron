package com.charron.api.security.tenant.infrastructure;

import com.charron.api.cargo.application.CargoRepository;
import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.commercial.application.CommercialCounterpartyRepository;
import com.charron.api.commercial.application.CommercialAgreementInput;
import com.charron.api.commercial.application.CommercialAgreementService;
import com.charron.api.commercial.application.CommercialCounterpartyService;
import com.charron.api.commercial.application.ShipmentCommercialAgreementRepository;
import com.charron.api.commercial.domain.*;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.location.application.OperationalLocationRepository;
import com.charron.api.location.domain.*;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.shipment.application.ShipmentService;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityCommercialAgreementTest {

    private static final Instant NOW =
            Instant.parse("2026-12-20T12:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CommercialCounterpartyRepository counterparties;

    @Autowired
    private ShipmentCommercialAgreementRepository agreements;

    @Autowired
    private OperationalLocationRepository locations;

    @Autowired
    private CargoRepository cargoRepository;

    @Autowired
    private ShipmentService shipmentService;

    @Autowired
    private CommercialAgreementService commercialService;

    @Autowired
    private CommercialCounterpartyService counterpartyService;

    private JdbcTemplate adminJdbc;

    private UUID organizationA;
    private UUID organizationB;

    private TenantContext contextA;
    private TenantContext contextB;

    private CommercialShipmentSnapshot snapshotA;
    private CommercialShipmentSnapshot snapshotB;

    // ========================================================
    // Test configuration and fixture creation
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

        contextA = createContext(organizationA);

        contextB = createContext(organizationB);

        snapshotA = createShipmentSnapshot(contextA);

        snapshotB = createShipmentSnapshot(contextB);
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();

        if (adminJdbc == null) {

            return;
        }

        try {

            if (organizationA != null) {

                removeFixtures(organizationA);
            }

        } finally {

            if (organizationB != null) {

                removeFixtures(organizationB);
            }
        }
    }

    private void removeFixtures(UUID organizationId) {

        adminJdbc.update("""
                DELETE FROM public.shipment_commercial_compensation
                WHERE organization_id = ?
                """,
                organizationId
        );

        adminJdbc.update("""
                DELETE FROM public.shipment_commercial_parties
                WHERE organization_id = ?
                """,
                organizationId
        );

        adminJdbc.update("""
                DELETE FROM public.shipment_commercial_agreements
                WHERE organization_id = ?
                """,
                organizationId
        );

        adminJdbc.update("""
                DELETE FROM public.commercial_counterparties
                WHERE organization_id = ?
                """,
                organizationId
        );

        OrganizationTestFixture.deleteOperationalFixtures(
                adminJdbc,
                organizationId
        );
    }

    // ========================================================
    // Counterparty persistence
    // ========================================================

    @Test
    void persistsCompleteCommercialCounterparty() {

        var counterparty = counterparty(
                organizationA,
                "Example Brokerage LLC"
        );

        inTenant(contextA, () -> {

            counterparties.insert(
                    organizationA,
                    counterparty
            );

            var restored = counterparties.findById(
                    organizationA,
                    counterparty.id()
            ).orElseThrow();

            assertEquals(counterparty, restored);

            return null;
        });
    }

    @Test
    void enforcesOptimisticCounterpartyUpdates() {

        var original = counterparty(
                organizationA,
                "Original Company LLC"
        );

        inTenant(contextA, () -> {

            counterparties.insert(
                    organizationA,
                    original
            );

            return null;
        });

        var updated = rename(
                original,
                "Renamed Company LLC",
                NOW.plusSeconds(1)
        );

        assertTrue(
                inTenant(contextA, () ->
                        counterparties.update(
                                organizationA,
                                original.updatedAt(),
                                updated
                        )
                )
        );

        var stale = rename(
                original,
                "Stale Modification LLC",
                NOW.plusSeconds(2)
        );

        assertFalse(
                inTenant(contextA, () ->
                        counterparties.update(
                                organizationA,
                                original.updatedAt(),
                                stale
                        )
                )
        );

        assertEquals(
                updated,
                inTenant(contextA, () ->
                        counterparties.findById(
                                organizationA,
                                original.id()
                        ).orElseThrow()
                )
        );
    }

    @Test
    void paginatesCounterpartiesDeterministically() {

        var second = counterparty(
                organizationA,
                "Zulu Brokerage LLC"
        );

        var first = counterparty(
                organizationA,
                "Alpha Brokerage LLC"
        );

        inTenant(contextA, () -> {

            counterparties.insert(organizationA, second);

            counterparties.insert(organizationA, first);

            assertEquals(
                    List.of(first),
                    counterparties.findPage(
                            organizationA,
                            1,
                            0
                    )
            );

            assertEquals(
                    List.of(second),
                    counterparties.findPage(
                            organizationA,
                            1,
                            1
                    )
            );

            return null;
        });
    }

    // ========================================================
    // Agreement aggregate persistence
    // ========================================================

    @Test
    void persistsCompleteCommercialAgreement() {

        var broker = counterparty(
                organizationA,
                "Example Brokerage LLC"
        );

        var agreement = agreement(

                contextA,

                snapshotA,

                1,

                List.of(
                        party(broker)
                ),

                List.of(
                        component(
                                1,
                                CommercialCompensation.ComponentType.LINEHAUL,
                                "1500"
                        ),
                        component(
                                2,
                                CommercialCompensation.ComponentType.FUEL_SURCHARGE,
                                "250"
                        ),
                        component(
                                3,
                                CommercialCompensation.ComponentType.ACCESSORIAL,
                                "100"
                        )
                )
        );

        inTenant(contextA, () -> {

            counterparties.insert(
                    organizationA,
                    broker
            );

            agreements.insert(
                    organizationA,
                    agreement
            );

            return null;
        });

        var restored = inTenant(contextA, () ->
                agreements.findById(
                        organizationA,
                        agreement.id()
                ).orElseThrow()
        );

        assertEquals(agreement, restored);

        assertEquals(
                250000L,
                restored.shipmentSnapshot()
                        .cargo()
                        .getFirst()
                        .measurements()
                        .weight()
                        .grams()
        );

        assertEquals(
                10,
                restored.shipmentSnapshot()
                        .cargo()
                        .getFirst()
                        .line()
                        .quantity()
        );

        assertEquals(
                1,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );

        assertEquals(
                1,
                count(
                        "shipment_commercial_parties",
                        organizationA
                )
        );

        assertEquals(
                3,
                count(
                        "shipment_commercial_compensation",
                        organizationA
                )
        );
    }

    @Test
    void retrievesAgreementWithoutOptionalChildren() {

        var agreement = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        persist(contextA, agreement);

        var restored = inTenant(contextA, () ->
                agreements.findLatest(
                        organizationA,
                        snapshotA.shipment().id()
                ).orElseThrow()
        );

        assertEquals(agreement, restored);

        assertTrue(restored.parties().isEmpty());

        assertTrue(restored.compensation().isEmpty());
    }

    @Test
    void preservesCommercialAgreementHistory() {

        var first = agreement(

                contextA,

                snapshotA,

                1,

                List.of(
                        unregisteredParty(
                                "Original Brokerage LLC"
                        )
                ),

                List.of(
                        component(
                                1,
                                CommercialCompensation.ComponentType.LINEHAUL,
                                "1500"
                        )
                )
        );

        var second = agreement(

                contextA,

                snapshotA,

                2,

                List.of(
                        unregisteredParty(
                                "Updated Brokerage LLC"
                        )
                ),

                List.of(
                        component(
                                1,
                                CommercialCompensation.ComponentType.LINEHAUL,
                                "1750"
                        ),
                        component(
                                2,
                                CommercialCompensation.ComponentType.ADJUSTMENT,
                                "-50"
                        )
                )
        );

        persist(contextA, first);

        persist(contextA, second);

        UUID shipmentId = snapshotA.shipment().id();

        inTenant(contextA, () -> {

            assertEquals(
                    second,
                    agreements.findLatest(
                            organizationA,
                            shipmentId
                    ).orElseThrow()
            );

            assertEquals(
                    List.of(second, first),
                    agreements.findHistory(
                            organizationA,
                            shipmentId,
                            10,
                            0
                    )
            );

            assertEquals(
                    List.of(second),
                    agreements.findHistory(
                            organizationA,
                            shipmentId,
                            1,
                            0
                    )
            );

            assertEquals(
                    List.of(first),
                    agreements.findHistory(
                            organizationA,
                            shipmentId,
                            1,
                            1
                    )
            );

            return null;
        });
    }

    @Test
    void preservesHistoricalPartyAfterCounterpartyUpdate() {

        var broker = counterparty(
                organizationA,
                "Original Brokerage LLC"
        );

        var agreement = agreement(

                contextA,

                snapshotA,

                1,

                List.of(party(broker)),

                List.of()
        );

        inTenant(contextA, () -> {

            counterparties.insert(
                    organizationA,
                    broker
            );

            agreements.insert(
                    organizationA,
                    agreement
            );

            return null;
        });

        var renamed = rename(
                broker,
                "Renamed Brokerage LLC",
                NOW.plusSeconds(1)
        );

        inTenant(contextA, () -> {

            assertTrue(
                    counterparties.update(
                            organizationA,
                            broker.updatedAt(),
                            renamed
                    )
            );

            return null;
        });

        var historical = inTenant(contextA, () ->
                agreements.findById(
                        organizationA,
                        agreement.id()
                ).orElseThrow()
        );

        assertEquals(

                "Original Brokerage LLC",

                historical.parties()
                        .getFirst()
                        .identity()
                        .companyName()
        );

        assertEquals(
                broker.id(),
                historical.parties()
                        .getFirst()
                        .counterpartyId()
        );
    }

    // ========================================================
    // Tenant isolation
    // ========================================================

    @Test
    void counterpartyAccessRemainsTenantIsolated() {

        var company = counterparty(
                organizationA,
                "Private Company LLC"
        );

        inTenant(contextA, () -> {

            counterparties.insert(
                    organizationA,
                    company
            );

            return null;
        });

        inTenant(contextB, () -> {

            assertTrue(
                    counterparties.findById(
                            organizationA,
                            company.id()
                    ).isEmpty()
            );

            assertTrue(
                    counterparties.findPage(
                            organizationA,
                            10,
                            0
                    ).isEmpty()
            );

            assertFalse(
                    counterparties.update(
                            organizationA,
                            company.updatedAt(),
                            rename(
                                    company,
                                    "Unauthorized Modification",
                                    NOW.plusSeconds(1)
                            )
                    )
            );

            return null;
        });
    }

    @Test
    void agreementAccessRemainsTenantIsolated() {

        var agreementA = agreement(
                contextA,
                snapshotA,
                1,
                List.of(unregisteredParty("Broker A")),
                List.of()
        );

        var agreementB = agreement(
                contextB,
                snapshotB,
                1,
                List.of(unregisteredParty("Broker B")),
                List.of()
        );

        persist(contextA, agreementA);

        persist(contextB, agreementB);

        inTenant(contextB, () -> {

            assertTrue(
                    agreements.findById(
                            organizationA,
                            agreementA.id()
                    ).isEmpty()
            );

            assertTrue(
                    agreements.findLatest(
                            organizationA,
                            snapshotA.shipment().id()
                    ).isEmpty()
            );

            assertTrue(
                    agreements.findHistory(
                            organizationA,
                            snapshotA.shipment().id(),
                            10,
                            0
                    ).isEmpty()
            );

            assertEquals(
                    agreementB,
                    agreements.findById(
                            organizationB,
                            agreementB.id()
                    ).orElseThrow()
            );

            return null;
        });
    }

    @Test
    void rejectsCrossOrganizationAgreementInsertion() {

        var agreement = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        assertThrows(
                DataAccessException.class,
                () -> inTenant(contextB, () -> {

                    agreements.insert(
                            organizationA,
                            agreement
                    );

                    return null;
                })
        );

        assertEquals(
                0,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void rejectsCrossOrganizationCounterpartyAssociation() {

        var brokerB = counterparty(
                organizationB,
                "Broker B"
        );

        inTenant(contextB, () -> {

            counterparties.insert(
                    organizationB,
                    brokerB
            );

            return null;
        });

        var agreement = agreement(

                contextA,

                snapshotA,

                1,

                List.of(

                        unregisteredParty(
                                "Valid Broker A"
                        ),

                        new CommercialPartySnapshot(

                                UUID.randomUUID(),

                                CommercialPartyRole.CUSTOMER,

                                1,

                                brokerB.id(),

                                brokerB.identity()
                        )
                ),

                List.of()
        );

        assertThrows(
                DataAccessException.class,
                () -> persist(contextA, agreement)
        );

        assertEquals(
                0,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );

        assertEquals(
                0,
                count(
                        "shipment_commercial_parties",
                        organizationA
                )
        );

        assertEquals(
                1,
                count(
                        "commercial_counterparties",
                        organizationB
                )
        );
    }

    // ========================================================
    // Transaction and revision protection
    // ========================================================

    @Test
    void rejectsDuplicateAgreementRevision() {

        var first = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        var duplicate = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        persist(contextA, first);

        assertThrows(
                DataAccessException.class,
                () -> persist(contextA, duplicate)
        );

        assertEquals(
                1,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void callerRollbackRemovesCompleteAgreement() {

        var agreement = agreement(

                contextA,

                snapshotA,

                1,

                List.of(
                        unregisteredParty("Example Broker")
                ),

                List.of(
                        component(
                                1,
                                CommercialCompensation.ComponentType.LINEHAUL,
                                "1500"
                        )
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> inTenant(contextA, () -> {

                    agreements.insert(
                            organizationA,
                            agreement
                    );

                    throw new IllegalStateException(
                            "Intentional caller rollback"
                    );
                })
        );

        for (String table : List.of(
                "shipment_commercial_agreements",
                "shipment_commercial_parties",
                "shipment_commercial_compensation"
        )) {

            assertEquals(
                    0,
                    count(table, organizationA)
            );
        }
    }

    @Test
    void rejectsInsertionWithoutTransaction() {

        var agreement = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        TenantContextHolder.establish(contextA);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> agreements.insert(
                            organizationA,
                            agreement
                    )
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    // ========================================================
    // Database privilege protection
    // ========================================================

    @Test
    void runtimeCannotModifyHistoricalAgreement() {

        var agreement = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        persist(contextA, agreement);

        assertThrows(
                DataAccessException.class,
                () -> inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                UPDATE public.shipment_commercial_agreements
                                SET agreed_total_amount = 1
                                WHERE id = ?
                                """,
                                agreement.id()
                        )
                )
        );
    }

    @Test
    void runtimeCannotDeleteHistoricalAgreement() {

        var agreement = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        persist(contextA, agreement);

        assertThrows(
                DataAccessException.class,
                () -> inTenant(contextA, () ->
                        jdbcTemplate.update("""
                                DELETE FROM public.shipment_commercial_agreements
                                WHERE id = ?
                                """,
                                agreement.id()
                        )
                )
        );
    }

    @Test
    void commercialTablesEnforceForcedRowLevelSecurity() {

        for (String table : List.of(

                "commercial_counterparties",

                "shipment_commercial_agreements",

                "shipment_commercial_parties",

                "shipment_commercial_compensation"

        )) {

            Boolean protectedTable =
                    adminJdbc.queryForObject("""
                            SELECT relrowsecurity
                                   AND relforcerowsecurity
                            FROM pg_class
                            WHERE oid = to_regclass(?)
                            """,

                            Boolean.class,

                            "public." + table
                    );

            assertEquals(
                    Boolean.TRUE,
                    protectedTable,
                    table
            );
        }
    }

    // ========================================================
    // Commercial application service
    // ========================================================

    @Test
    void serviceCreatesSequentialAgreementRevisions() {

        UUID shipmentId = snapshotA.shipment().id();

        long demandRevision =
                snapshotA.shipment().demandRevision();

        var first = inTenant(contextA, () ->
                commercialService.append(
                        organizationA,
                        shipmentId,
                        demandRevision,
                        0,
                        commercialInput(null)
                )
        );

        var second = inTenant(contextA, () ->
                commercialService.append(
                        organizationA,
                        shipmentId,
                        demandRevision,
                        1,
                        commercialInput(null)
                )
        );

        assertEquals(1, first.agreementRevision());

        assertEquals(2, second.agreementRevision());

        assertEquals(contextA.userId(), first.recordedByUserId());

        assertEquals(snapshotA, first.shipmentSnapshot());

        assertNotEquals(first.id(), second.id());

        assertEquals(
                2,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void serviceRejectsStaleShipmentDemandRevision() {

        assertThrows(
                org.springframework.dao.OptimisticLockingFailureException.class,
                () -> inTenant(contextA, () ->
                        commercialService.append(
                                organizationA,
                                snapshotA.shipment().id(),
                                snapshotA.shipment().demandRevision() + 1,
                                0,
                                commercialInput(null)
                        )
                )
        );

        assertEquals(
                0,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void serviceRejectsStaleCommercialRevision() {

        inTenant(contextA, () ->
                commercialService.append(
                        organizationA,
                        snapshotA.shipment().id(),
                        snapshotA.shipment().demandRevision(),
                        0,
                        commercialInput(null)
                )
        );

        assertThrows(
                org.springframework.dao.OptimisticLockingFailureException.class,
                () -> inTenant(contextA, () ->
                        commercialService.append(
                                organizationA,
                                snapshotA.shipment().id(),
                                snapshotA.shipment().demandRevision(),
                                0,
                                commercialInput(null)
                        )
                )
        );

        assertEquals(
                1,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void serviceCreatesShipmentAndAgreementAtomically() {

        String reference = "IMPORTED-" + UUID.randomUUID();

        var agreement = createShipmentWithCommercialInput(
                reference,
                commercialInput(null)
        );

        assertEquals(
                reference,
                agreement.shipmentSnapshot()
                        .shipment()
                        .reference()
        );

        assertEquals(1, agreement.agreementRevision());

        assertEquals(contextA.userId(), agreement.recordedByUserId());

        assertEquals(1, shipmentCount(reference));

        assertEquals(
                1,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void failedCommercialCreationRollsBackNewShipment() {

        String reference = "FAILED-" + UUID.randomUUID();

        assertThrows(
                java.util.NoSuchElementException.class,
                () -> createShipmentWithCommercialInput(
                        reference,
                        commercialInput(UUID.randomUUID())
                )
        );

        assertEquals(0, shipmentCount(reference));

        assertEquals(
                0,
                count(
                        "shipment_commercial_agreements",
                        organizationA
                )
        );
    }

    @Test
    void serviceRejectsMissingCommercialPermissions() {

        var restricted = new TenantContext(
                contextA.userId(),
                organizationA,
                contextA.membershipId(),
                OrganizationRole.OPERATOR,
                java.util.Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA,
                        OrganizationPermission.MANAGE_SHIPMENTS
                )
        );

        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> inTenant(restricted, () ->
                        commercialService.append(
                                organizationA,
                                snapshotA.shipment().id(),
                                snapshotA.shipment().demandRevision(),
                                0,
                                commercialInput(null)
                        )
                )
        );

        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> inTenant(restricted, () ->
                        commercialService.findLatest(
                                organizationA,
                                snapshotA.shipment().id()
                        )
                )
        );
    }

    @Test
    void serviceRejectsCrossOrganizationAccess() {

        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> inTenant(contextB, () ->
                        commercialService.findLatest(
                                organizationA,
                                snapshotA.shipment().id()
                        )
                )
        );
    }

    private CommercialAgreementInput commercialInput(
            UUID counterpartyId
    ) {

        var fixture = agreement(
                contextA,
                snapshotA,
                1,
                List.of(),
                List.of()
        );

        return new CommercialAgreementInput(

                fixture.terms(),

                List.of(
                        new CommercialAgreementInput.PartyInput(
                                CommercialPartyRole.BROKER,
                                counterpartyId,
                                identity("Reviewed Brokerage LLC")
                        )
                ),

                List.of(
                        new CommercialAgreementInput.CompensationInput(
                                CommercialCompensation.ComponentType.LINEHAUL,
                                "Reviewed linehaul",
                                new CommercialMoney(
                                        "USD",
                                        new BigDecimal("1500")
                                )
                        )
                )
        );
    }

    private ShipmentCommercialAgreement createShipmentWithCommercialInput(
            String reference,
            CommercialAgreementInput input
    ) {

        var shipment = snapshotA.shipment();

        // Intentionally do not establish an outer transaction.
        // The application service must own the transaction.

        TenantContextHolder.establish(contextA);

        try {

            return commercialService.createShipmentWithAgreement(

                    organizationA,

                    reference,

                    shipment.originLocationId(),

                    shipment.destinationLocationId(),

                    shipment.availableForPickupAt(),

                    shipment.deliveryWindowStart(),

                    shipment.deliveryWindowEnd(),

                    List.of(
                            new ShipmentService.RequestedCargo(
                                    shipment.cargo().getFirst().cargoId(),
                                    10
                            )
                    ),

                    input
            );

        } finally {

            TenantContextHolder.clear();
        }
    }

    private int shipmentCount(String reference) {

        return adminJdbc.queryForObject(
                """
                SELECT COUNT(*)::INTEGER
                FROM public.shipments
                WHERE organization_id = ?
                  AND reference = ?
                """,
                Integer.class,
                organizationA,
                reference
        );
    }

    // ========================================================
    // Concurrent commercial revision protection
    // ========================================================

    @Test
    void concurrentAgreementRevisionsAreSerialized()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        UUID shipmentId = snapshotA.shipment().id();

        long demandRevision =
                snapshotA.shipment().demandRevision();

        try {

            Future<ShipmentCommercialAgreement> first =
                    executor.submit(() ->
                            inTenant(contextA, () -> {

                                var agreement =
                                        commercialService.append(
                                                organizationA,
                                                shipmentId,
                                                demandRevision,
                                                0,
                                                commercialInput(null)
                                        );

                                blockingPid.complete(
                                        jdbcTemplate.queryForObject(
                                                "SELECT pg_backend_pid()",
                                                Integer.class
                                        )
                                );

                                awaitCommercialLatch(
                                        releaseFirst
                                );

                                return agreement;
                            })
                    );

            int pid = blockingPid.get(
                    10,
                    TimeUnit.SECONDS
            );

            Future<?> second = executor.submit(() ->

                    assertThrows(

                            org.springframework.dao.OptimisticLockingFailureException.class,

                            () -> inTenant(contextA, () ->
                                    commercialService.append(
                                            organizationA,
                                            shipmentId,
                                            demandRevision,
                                            0,
                                            commercialInput(null)
                                    )
                            )
                    )
            );

            // Verify actual PostgreSQL lock contention.
            // Do not depend only on thread timing.

            awaitCommercialBlocking(pid);

            assertFalse(second.isDone());

            releaseFirst.countDown();

            assertEquals(
                    1,
                    first.get(
                            10,
                            TimeUnit.SECONDS
                    ).agreementRevision()
            );

            second.get(
                    10,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    1,
                    count(
                            "shipment_commercial_agreements",
                            organizationA
                    )
            );

            var next = inTenant(contextA, () ->
                    commercialService.append(
                            organizationA,
                            shipmentId,
                            demandRevision,
                            1,
                            commercialInput(null)
                    )
            );

            assertEquals(2, next.agreementRevision());

        } finally {

            releaseFirst.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    private void awaitCommercialBlocking(int blockingPid)
            throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            Boolean blocked = adminJdbc.queryForObject(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM pg_stat_activity activity
                        WHERE activity.datname = current_database()
                          AND activity.usename = 'charron_test_runtime'
                          AND activity.wait_event_type = 'Lock'
                          AND ? = ANY(pg_blocking_pids(activity.pid))
                    )
                    """,

                    Boolean.class,

                    blockingPid
            );

            if (Boolean.TRUE.equals(blocked)) {

                return;
            }

            Thread.sleep(25);
        }

        fail("Expected commercial revision lock contention");
    }

    private void awaitCommercialLatch(
            CountDownLatch latch
    ) {

        try {

            assertTrue(
                    latch.await(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Commercial transaction timed out"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Commercial transaction interrupted",
                    exception
            );
        }
    }

    // ========================================================
    // Counterparty application service
    // ========================================================

    @Test
    void counterpartyServiceRegistersAndModifiesCompany() {

        var original = inTenant(contextA, () ->
                counterpartyService.create(
                        organizationA,
                        "SERVICE-CP-001",
                        identity("Original Company LLC"),
                        null
                )
        );

        var modified = inTenant(contextA, () ->
                counterpartyService.modify(
                        organizationA,
                        original.id(),
                        original.updatedAt(),
                        original.reference(),
                        identity("Modified Company LLC"),
                        null
                )
        );

        assertEquals(original.id(), modified.id());

        assertEquals(
                original.createdAt(),
                modified.createdAt()
        );

        assertTrue(
                modified.updatedAt().isAfter(
                        original.updatedAt()
                )
        );

        assertEquals(
                "Modified Company LLC",
                modified.identity().companyName()
        );

        assertEquals(
                modified,
                inTenant(contextA, () ->
                        counterpartyService.findById(
                                organizationA,
                                modified.id()
                        ).orElseThrow()
                )
        );
    }

    @Test
    void counterpartyServicePreservesNoOpTimestamp() {

        var original = inTenant(contextA, () ->
                counterpartyService.create(
                        organizationA,
                        "NOOP-CP-001",
                        identity("Example Company LLC"),
                        null
                )
        );

        var unchanged = inTenant(contextA, () ->
                counterpartyService.modify(
                        organizationA,
                        original.id(),
                        original.updatedAt(),
                        original.reference(),
                        original.identity(),
                        original.taxIdentifier()
                )
        );

        assertEquals(original, unchanged);
    }

    @Test
    void counterpartyServiceRejectsStaleModification() {

        var original = inTenant(contextA, () ->
                counterpartyService.create(
                        organizationA,
                        "STALE-CP-001",
                        identity("Original Company LLC"),
                        null
                )
        );

        inTenant(contextA, () ->
                counterpartyService.modify(
                        organizationA,
                        original.id(),
                        original.updatedAt(),
                        original.reference(),
                        identity("Updated Company LLC"),
                        null
                )
        );

        assertThrows(
                org.springframework.dao.OptimisticLockingFailureException.class,

                () -> inTenant(contextA, () ->
                        counterpartyService.modify(
                                organizationA,
                                original.id(),
                                original.updatedAt(),
                                original.reference(),
                                identity("Stale Company LLC"),
                                null
                        )
                )
        );
    }

    @Test
    void counterpartyServiceEnforcesCommercialPermissions() {

        var operator = new TenantContext(
                contextA.userId(),
                organizationA,
                contextA.membershipId(),
                OrganizationRole.OPERATOR,
                java.util.Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );

        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,

                () -> inTenant(operator, () ->
                        counterpartyService.create(
                                organizationA,
                                null,
                                identity("Unauthorized Company LLC"),
                                null
                        )
                )
        );

        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,

                () -> inTenant(operator, () ->
                        counterpartyService.findPage(
                                organizationA,
                                10,
                                0
                        )
                )
        );
    }

    // ========================================================
    // Fixture helpers
    // ========================================================

    private TenantContext createContext(
            UUID organizationId
    ) {

        return new TenantContext(

                UUID.randomUUID(),

                organizationId,

                UUID.randomUUID(),

                OrganizationRole.OWNER,

                EnumSet.allOf(
                        OrganizationPermission.class
                )
        );
    }

    private CommercialShipmentSnapshot createShipmentSnapshot(
            TenantContext context
    ) {

        return inTenant(context, () -> {

            UUID organizationId =
                    context.organizationId();

            var origin = location(
                    organizationId,
                    "Origin Warehouse",
                    39.7392,
                    -104.9903
            );

            var destination = location(
                    organizationId,
                    "Destination Warehouse",
                    40.5853,
                    -105.0844
            );

            locations.insert(
                    organizationId,
                    origin
            );

            locations.insert(
                    organizationId,
                    destination
            );

            Cargo cargo = new Cargo(

                    UUID.randomUUID(),

                    "Packaged produce",

                    "CARGO-" + UUID.randomUUID(),

                    "Synthetic commercial test cargo"
            );

            cargo.setMeasurements(
                    new CargoMeasurements(

                            new Weight(250000),

                            new Dimensions(
                                    1200,
                                    1000,
                                    1500
                            )
                    )
            );

            cargoRepository.insert(
                    organizationId,
                    cargo
            );

            var shipment = shipmentService.create(

                    organizationId,

                    "LOAD-" + UUID.randomUUID(),

                    origin.id(),

                    destination.id(),

                    NOW.plusSeconds(3600),

                    NOW.plusSeconds(7200),

                    NOW.plusSeconds(14400),

                    List.of(
                            new ShipmentService.RequestedCargo(
                                    cargo.getId(),
                                    10
                            )
                    )
            );

            Cargo persistedCargo =
                    cargoRepository.findById(
                            organizationId,
                            cargo.getId()
                    ).orElseThrow();

            return CommercialShipmentSnapshot.capture(

                    shipment,

                    locations.findById(
                            organizationId,
                            origin.id()
                    ).orElseThrow(),

                    locations.findById(
                            organizationId,
                            destination.id()
                    ).orElseThrow(),

                    List.of(
                            CommercialCargoSnapshot.capture(
                                    shipment.cargo().getFirst(),
                                    persistedCargo
                            )
                    )
            );
        });
    }

    private OperationalLocation location(

            UUID organizationId,

            String name,

            double latitude,

            double longitude

    ) {

        return new OperationalLocation(

                UUID.randomUUID(),

                organizationId,

                null,

                name,

                LocationType.WAREHOUSE,

                "100 Example Street",

                null,

                "Denver",

                "CO",

                "80202",

                "US",

                new GeographicCoordinates(
                        latitude,
                        longitude
                ),

                CoordinateSource.USER_PROVIDED,

                NOW,

                NOW
        );
    }

    private CommercialCounterparty counterparty(

            UUID organizationId,

            String name

    ) {

        return new CommercialCounterparty(

                UUID.randomUUID(),

                organizationId,

                "CP-" + UUID.randomUUID(),

                identity(name),

                null,

                NOW,

                NOW
        );
    }

    private CommercialPartyIdentity identity(
            String name
    ) {

        return new CommercialPartyIdentity(

                name,

                "US",

                "00123456",

                "9876543",

                "Example Contact",

                "dispatch@example.com",

                "555-0100",

                "100 Example Street"
        );
    }

    private CommercialCounterparty rename(

            CommercialCounterparty original,

            String name,

            Instant updatedAt

    ) {

        return new CommercialCounterparty(

                original.id(),

                original.organizationId(),

                original.reference(),

                identity(name),

                original.taxIdentifier(),

                original.createdAt(),

                updatedAt
        );
    }

    private CommercialPartySnapshot party(
            CommercialCounterparty counterparty
    ) {

        return new CommercialPartySnapshot(

                UUID.randomUUID(),

                CommercialPartyRole.BROKER,

                1,

                counterparty.id(),

                counterparty.identity()
        );
    }

    private CommercialPartySnapshot unregisteredParty(
            String name
    ) {

        return new CommercialPartySnapshot(

                UUID.randomUUID(),

                CommercialPartyRole.BROKER,

                1,

                null,

                identity(name)
        );
    }

    private CommercialCompensation component(

            int ordinal,

            CommercialCompensation.ComponentType type,

            String amount

    ) {

        return new CommercialCompensation(

                UUID.randomUUID(),

                ordinal,

                type,

                null,

                new CommercialMoney(
                        "USD",
                        new BigDecimal(amount)
                )
        );
    }

    private ShipmentCommercialAgreement agreement(

            TenantContext context,

            CommercialShipmentSnapshot snapshot,

            long revision,

            List<CommercialPartySnapshot> parties,

            List<CommercialCompensation> compensation

    ) {

        var terms = new CommercialTerms(

                CommercialTerms.SourceType.RATE_CONFIRMATION,

                CommercialTerms.Status.AGREED,

                CommercialTerms.CompensationDirection.RECEIVABLE,

                "RC-" + UUID.randomUUID(),

                "PO-001",

                LocalDate.of(2026, 12, 20),

                "USD",

                new CommercialMoney(
                        "USD",
                        new BigDecimal("1850")
                ),

                "Net 30",

                "USD 50 per hour",

                null,

                null,

                null
        );

        return new ShipmentCommercialAgreement(

                UUID.randomUUID(),

                context.organizationId(),

                revision,

                snapshot,

                terms,

                parties,

                compensation,

                context.userId(),

                NOW
        );
    }

    private void persist(

            TenantContext context,

            ShipmentCommercialAgreement agreement

    ) {

        inTenant(context, () -> {

            agreements.insert(
                    context.organizationId(),
                    agreement
            );

            return null;
        });
    }

    private int count(

            String table,

            UUID organizationId

    ) {

        if (!List.of(

                "commercial_counterparties",

                "shipment_commercial_agreements",

                "shipment_commercial_parties",

                "shipment_commercial_compensation"

        ).contains(table)) {

            throw new IllegalArgumentException(
                    "Unexpected commercial table"
            );
        }

        return adminJdbc.queryForObject(

                "SELECT COUNT(*)::INTEGER "
                        + "FROM public." + table
                        + " WHERE organization_id = ?",

                Integer.class,

                organizationId
        );
    }

    private <T> T inTenant(

            TenantContext context,

            Supplier<T> operation

    ) {

        TenantContextHolder.establish(context);

        try {

            return new TransactionTemplate(
                    transactionManager
            ).execute(
                    status -> operation.get()
            );

        } finally {

            TenantContextHolder.clear();
        }
    }
}