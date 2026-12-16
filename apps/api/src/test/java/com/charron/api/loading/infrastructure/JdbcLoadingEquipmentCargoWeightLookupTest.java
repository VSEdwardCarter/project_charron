package com.charron.api.loading.infrastructure;

import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcLoadingEquipmentCargoWeightLookupTest {

    @Autowired
    private JdbcLoadingEquipmentCargoWeightLookup lookup;

    @Autowired
    private JdbcLoadingPlanCargoRepository cargoRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID organizationId;
    private UUID movementId;
    private UUID equipmentId;
    private UUID loadingPlanId;

    private Instant now;

    @BeforeEach
    void setUp() {

        now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        movementId = createMovement(organizationId);

        equipmentId = createEquipment(organizationId);

        loadingPlanId = createLoadingPlan(
                organizationId,
                movementId,
                equipmentId,
                createCargoSpace(equipmentId)
        );
    }

    private UUID createMovement(UUID organization) {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO movements (
                    organization_id,
                    id, reference, origin, destination,
                    planned_departure, planned_arrival,
                    status, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                organization,
                id,
                "PAYLOAD-TEST-" + id,
                "Denver, CO",
                "Dallas, TX",
                Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                "PLANNED",
                Timestamp.from(now),
                Timestamp.from(now)
        );

        return id;
    }

    private UUID createEquipment(UUID organization) {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO equipment (
                    organization_id,
                    id,
                    name,
                    category
                )
                VALUES (?, ?, ?, ?)
                """,
                organization,
                id,
                "Payload Test Trailer " + id,
                "TRAILER"
        );

        return id;
    }

    private UUID createCargoSpace(UUID equipment) {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO equipment_cargo_spaces (
                    id,
                    equipment_id,
                    name,
                    space_type,
                    usable_length_mm,
                    usable_width_mm,
                    usable_height_mm
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                equipment,
                "Cargo Compartment " + id,
                "ENCLOSED",
                7000L,
                2400L,
                2500L
        );

        return id;
    }

    private UUID createLoadingPlan(
            UUID organization,
            UUID movement,
            UUID equipment,
            UUID cargoSpace
    ) {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO loading_plans (
                    organization_id,
                    id,
                    movement_id,
                    equipment_id,
                    cargo_space_id,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                organization,
                id,
                movement,
                equipment,
                cargoSpace,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        return id;
    }

    private UUID createCargo(
            UUID organization,
            Long unitWeightGrams
    ) {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO cargo (
                    organization_id,
                    id,
                    name,
                    reference,
                    description,
                    weight_grams,
                    length_mm,
                    width_mm,
                    height_mm,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                organization,
                id,
                "Payload Test Cargo",
                "PAYLOAD-" + id,
                "Aggregate weight integration test",
                unitWeightGrams,
                1200L,
                1000L,
                500L,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        return id;
    }

    private LoadingPlanCargo assign(
            UUID organization,
            UUID plan,
            UUID cargo,
            int quantity
    ) {

        LoadingPlanCargo line = LoadingPlanCargo.create(
                plan,
                cargo,
                quantity
        );

        cargoRepository.insert(
                organization,
                line
        );

        return line;
    }

    private LoadingPlanCargo assign(
            UUID plan,
            Long unitWeightGrams,
            int quantity
    ) {

        return assign(
                organizationId,
                plan,
                createCargo(
                        organizationId,
                        unitWeightGrams
                ),
                quantity
        );
    }

    private void assertSummary(
            long expectedLines,
            long expectedUnknownLines,
            BigInteger expectedWeight
    ) {

        var summary = lookup.summarize(
                organizationId,
                movementId,
                equipmentId
        );

        assertEquals(
                expectedLines,
                summary.assignedCargoLines()
        );

        assertEquals(
                expectedUnknownLines,
                summary.unknownWeightLines()
        );

        assertEquals(
                expectedWeight,
                summary.knownWeightGrams()
        );

        assertEquals(
                expectedUnknownLines == 0,
                summary.hasCompleteWeight()
        );

        assertEquals(
                expectedLines > 0,
                summary.hasAssignedCargo()
        );
    }

    @Test
    void returnsZeroWhenEquipmentHasNoAssignedCargo() {

        assertSummary(
                0,
                0,
                BigInteger.ZERO
        );
    }

    @Test
    void multipliesUnitWeightsByAssignedQuantities() {

        assign(loadingPlanId, 500_000L, 3);
        assign(loadingPlanId, 250_000L, 2);

        assertSummary(
                2,
                0,
                BigInteger.valueOf(2_000_000L)
        );
    }

    @Test
    void combinesCargoAcrossMultipleEquipmentCargoSpaces() {

        UUID secondPlan = createLoadingPlan(
                organizationId,
                movementId,
                equipmentId,
                createCargoSpace(equipmentId)
        );

        UUID cargoId = createCargo(
                organizationId,
                500_000L
        );

        assign(
                organizationId,
                loadingPlanId,
                cargoId,
                3
        );

        assign(
                organizationId,
                secondPlan,
                cargoId,
                2
        );

        assertSummary(
                2,
                0,
                BigInteger.valueOf(2_500_000L)
        );
    }

    @Test
    void excludesOtherEquipmentWithinSameMovement() {

        assign(loadingPlanId, 500_000L, 2);

        UUID otherEquipment =
                createEquipment(organizationId);

        UUID otherPlan = createLoadingPlan(
                organizationId,
                movementId,
                otherEquipment,
                createCargoSpace(otherEquipment)
        );

        assign(otherPlan, 900_000L, 5);

        assertSummary(
                1,
                0,
                BigInteger.valueOf(1_000_000L)
        );
    }

    @Test
    void excludesSameEquipmentWithinDifferentMovement() {

        assign(loadingPlanId, 500_000L, 2);

        UUID otherMovement =
                createMovement(organizationId);

        UUID otherPlan = createLoadingPlan(
                organizationId,
                otherMovement,
                equipmentId,
                createCargoSpace(equipmentId)
        );

        assign(otherPlan, 900_000L, 5);

        assertSummary(
                1,
                0,
                BigInteger.valueOf(1_000_000L)
        );
    }

    @Test
    void excludesCargoBelongingToOtherOrganizations() {

        assign(loadingPlanId, 500_000L, 2);

        UUID otherOrganization =
                OrganizationTestFixture.create(jdbcTemplate);

        UUID otherMovement =
                createMovement(otherOrganization);

        UUID otherEquipment =
                createEquipment(otherOrganization);

        UUID otherPlan = createLoadingPlan(
                otherOrganization,
                otherMovement,
                otherEquipment,
                createCargoSpace(otherEquipment)
        );

        UUID otherCargo = createCargo(
                otherOrganization,
                900_000L
        );

        assign(
                otherOrganization,
                otherPlan,
                otherCargo,
                5
        );

        assertSummary(
                1,
                0,
                BigInteger.valueOf(1_000_000L)
        );

        var crossOrganization = lookup.summarize(
                otherOrganization,
                movementId,
                equipmentId
        );

        assertEquals(
                0,
                crossOrganization.assignedCargoLines()
        );

        assertEquals(
                BigInteger.ZERO,
                crossOrganization.knownWeightGrams()
        );
    }

    @Test
    void preservesKnownSubtotalWhenCargoWeightUnknown() {

        assign(loadingPlanId, 500_000L, 2);
        assign(loadingPlanId, null, 3);

        assertSummary(
                2,
                1,
                BigInteger.valueOf(1_000_000L)
        );
    }

    @Test
    void distinguishesUnknownWeightFromEmptyAssignments() {

        assign(loadingPlanId, null, 3);

        assertSummary(
                1,
                1,
                BigInteger.ZERO
        );
    }

    @Test
    void preservesWeightBeyondJavaLongCapacity() {

        assign(loadingPlanId, Long.MAX_VALUE, 2);

        BigInteger expected =
                BigInteger.valueOf(Long.MAX_VALUE)
                        .multiply(BigInteger.TWO);

        assertSummary(
                1,
                0,
                expected
        );
    }

    @Test
    void reflectsUpdatedCargoQuantity() {

        LoadingPlanCargo line = assign(
                loadingPlanId,
                500_000L,
                2
        );

        assertSummary(
                1,
                0,
                BigInteger.valueOf(1_000_000L)
        );

        cargoRepository.updateQuantity(
                organizationId,
                line.withQuantity(5)
        );

        assertSummary(
                1,
                0,
                BigInteger.valueOf(2_500_000L)
        );
    }

    @Test
    void reflectsRemovedCargoAssignment() {

        LoadingPlanCargo line = assign(
                loadingPlanId,
                500_000L,
                2
        );

        cargoRepository.deleteById(
                organizationId,
                line.id()
        );

        assertSummary(
                0,
                0,
                BigInteger.ZERO
        );
    }

    @Test
    void usesCurrentCatalogWeightRatherThanHistoricalWeight() {

        UUID cargoId = createCargo(
                organizationId,
                500_000L
        );

        assign(
                organizationId,
                loadingPlanId,
                cargoId,
                2
        );

        assertSummary(
                1,
                0,
                BigInteger.valueOf(1_000_000L)
        );

        jdbcTemplate.update("""
                UPDATE cargo
                SET weight_grams = ?,
                    updated_at = ?
                WHERE organization_id = ?
                  AND id = ?
                """,
                750_000L,
                Timestamp.from(now),
                organizationId,
                cargoId
        );

        assertSummary(
                1,
                0,
                BigInteger.valueOf(1_500_000L)
        );
    }
}