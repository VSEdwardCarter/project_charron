package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;
import com.charron.api.loading.application.LoadingPlanArrangementFreshnessService;
import com.charron.api.loading.domain.LoadingPlanArrangement;
import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class LoadingArrangementCrossSpaceIntegrationTest {

    @Autowired
    private LoadingPlanArrangementGenerationService generationService;

    @Autowired
    private LoadingPlanArrangementFreshnessService freshnessService;

    @Autowired
    private JdbcLoadingPlanCargoRepository cargoRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper objectMapper;

    private UUID organizationId;
    private UUID movementId;
    private UUID equipmentId;

    private UUID cargoSpaceA;
    private UUID cargoSpaceB;

    private UUID planA;
    private UUID planB;

    private LoadingPlanCargo cargoLineA;
    private LoadingPlanCargo cargoLineB;

    private Instant now;

    @BeforeEach
    void setUp() {

        now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        movementId = createMovement();

        equipmentId = createEquipment();

        registerEquipmentSpecifications(equipmentId);

        assignEquipmentToMovement(equipmentId);

        cargoSpaceA = createCargoSpace(equipmentId);
        cargoSpaceB = createCargoSpace(equipmentId);

        planA = createLoadingPlan(
                equipmentId,
                cargoSpaceA
        );

        planB = createLoadingPlan(
                equipmentId,
                cargoSpaceB
        );

        cargoLineA = assignCargo(
                planA,
                1_000_000L,
                4
        );

        cargoLineB = assignCargo(
                planB,
                1_000_000L,
                3
        );
    }

    private UUID createMovement() {

        UUID id = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO movements (
                    organization_id,
                    id,
                    reference,
                    origin,
                    destination,
                    planned_departure,
                    planned_arrival,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                id,
                "CROSS-SPACE-" + id,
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

    private UUID createEquipment() {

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
                organizationId,
                id,
                "Cross-Space Test Trailer " + id,
                "TRAILER"
        );

        return id;
    }

    private void registerEquipmentSpecifications(
            UUID equipment
    ) {

        jdbcTemplate.update("""
                INSERT INTO equipment_specifications (
                    equipment_id,
                    length_mm,
                    width_mm,
                    height_mm,
                    weight_specifications_present,
                    empty_weight_grams,
                    gross_weight_rating_grams,
                    rated_payload_capacity_grams
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                equipment,
                15000L,
                2500L,
                3000L,
                true,
                5_000_000L,
                15_000_000L,
                10_000_000L
        );
    }

    private void assignEquipmentToMovement(
            UUID equipment
    ) {

        jdbcTemplate.update("""
                INSERT INTO movement_equipment_assignments (
                    organization_id,
                    id,
                    movement_id,
                    equipment_id,
                    role,
                    assigned_at
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                UUID.randomUUID(),
                movementId,
                equipment,
                "CARGO_CARRIER",
                Timestamp.from(now)
        );
    }

    private UUID createCargoSpace(
            UUID equipment
    ) {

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
                "Cross-Space Compartment " + id,
                "ENCLOSED",
                7000L,
                2400L,
                2500L
        );

        return id;
    }

    private UUID createLoadingPlan(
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
                organizationId,
                id,
                movementId,
                equipment,
                cargoSpace,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        return id;
    }

    private UUID createCargo(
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
                organizationId,
                id,
                "Cross-Space Test Cargo",
                "CROSS-SPACE-" + id,
                "Cross-space arrangement integration test",
                unitWeightGrams,
                1200L,
                1000L,
                500L,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        return id;
    }

    private LoadingPlanCargo assignCargo(
            UUID plan,
            Long unitWeightGrams,
            int quantity
    ) {

        LoadingPlanCargo line = LoadingPlanCargo.create(
                plan,
                createCargo(unitWeightGrams),
                quantity
        );

        cargoRepository.insert(
                organizationId,
                line
        );

        return line;
    }

    private LoadingPlanArrangement generateA() {

        return generationService.generateAndSave(
                organizationId,
                planA
        );
    }

    private boolean isCurrent(
            LoadingPlanArrangement arrangement
    ) {

        return freshnessService.isCurrent(
                organizationId,
                arrangement
        );
    }

    private JsonNode preview(
            LoadingPlanArrangement arrangement
    ) {

        return objectMapper.readTree(
                arrangement.previewSnapshot()
        );
    }

    private JsonNode payload(
            LoadingPlanArrangement arrangement
    ) {

        return preview(arrangement)
                .path("payloadFeasibility");
    }

    private void changeQuantityB(
            int quantity
    ) {

        cargoLineB = cargoLineB.withQuantity(quantity);

        cargoRepository.updateQuantity(
                organizationId,
                cargoLineB
        );
    }

    private void assertCargoAUnchanged() {

        var lines = cargoRepository.findByLoadingPlanId(
                organizationId,
                planA
        );

        assertEquals(1, lines.size());

        assertEquals(
                cargoLineA.id(),
                lines.getFirst().id()
        );

        assertEquals(
                cargoLineA.cargoId(),
                lines.getFirst().cargoId()
        );

        assertEquals(
                4,
                lines.getFirst().quantity()
        );
    }

    @Test
    void generatedArrangementIsCurrentAndValid() {

        var arrangement = generateA();

        assertEquals(
                "VALID",
                arrangement.status()
        );

        assertEquals(
                "VALID",
                preview(arrangement)
                        .path("spatialStatus")
                        .asText()
        );

        assertEquals(
                "FEASIBLE",
                payload(arrangement)
                        .path("status")
                        .asText()
        );

        assertEquals(
                "7000000",
                payload(arrangement)
                        .path("totalWeightGrams")
                        .asText()
        );

        assertEquals(
                3_000_000L,
                payload(arrangement)
                        .path("remainingPayloadGrams")
                        .asLong()
        );

        assertEquals(
                4,
                preview(arrangement)
                        .path("placements")
                        .size()
        );

        assertTrue(isCurrent(arrangement));
    }

    @Test
    void arrangementBecomesStaleWhenOtherSpaceQuantityIncreases() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        changeQuantityB(5);

        assertCargoAUnchanged();

        assertFalse(isCurrent(arrangement));

        var regenerated = generateA();

        assertEquals("VALID", regenerated.status());

        assertEquals(
                "9000000",
                payload(regenerated)
                        .path("totalWeightGrams")
                        .asText()
        );

        assertEquals(
                1_000_000L,
                payload(regenerated)
                        .path("remainingPayloadGrams")
                        .asLong()
        );

        assertTrue(isCurrent(regenerated));
    }

    @Test
    void arrangementBecomesStaleWhenOtherSpaceCargoIsRemoved() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        cargoRepository.deleteById(
                organizationId,
                cargoLineB.id()
        );

        assertCargoAUnchanged();

        assertFalse(isCurrent(arrangement));

        var regenerated = generateA();

        assertEquals(
                "4000000",
                payload(regenerated)
                        .path("totalWeightGrams")
                        .asText()
        );

        assertTrue(isCurrent(regenerated));
    }

    @Test
    void detectsCrossSpaceEquipmentOverload() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        changeQuantityB(7);

        assertCargoAUnchanged();

        assertFalse(isCurrent(arrangement));

        var overloaded = generateA();

        assertEquals(
                "INVALID",
                overloaded.status()
        );

        assertEquals(
                "EXCEEDS_CAPACITY",
                payload(overloaded)
                        .path("status")
                        .asText()
        );

        assertEquals(
                "11000000",
                payload(overloaded)
                        .path("totalWeightGrams")
                        .asText()
        );

        assertEquals(
                "NOT_EVALUATED",
                preview(overloaded)
                        .path("spatialStatus")
                        .asText()
        );

        assertTrue(
                preview(overloaded)
                        .path("placements")
                        .isEmpty()
        );

        assertTrue(isCurrent(overloaded));
    }

    @Test
    void recoversAfterEquipmentOverloadIsResolved() {

        changeQuantityB(7);

        var overloaded = generateA();

        assertEquals("INVALID", overloaded.status());

        assertTrue(isCurrent(overloaded));

        changeQuantityB(5);

        assertFalse(isCurrent(overloaded));

        var recovered = generateA();

        assertEquals("VALID", recovered.status());

        assertEquals(
                "9000000",
                payload(recovered)
                        .path("totalWeightGrams")
                        .asText()
        );

        assertEquals(
                4,
                preview(recovered)
                        .path("placements")
                        .size()
        );

        assertTrue(isCurrent(recovered));
    }

    @Test
    void unrelatedEquipmentCargoDoesNotInvalidateArrangement() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        UUID otherEquipment = createEquipment();

        UUID otherSpace = createCargoSpace(
                otherEquipment
        );

        UUID otherPlan = createLoadingPlan(
                otherEquipment,
                otherSpace
        );

        assignCargo(
                otherPlan,
                1_000_000L,
                20
        );

        assertCargoAUnchanged();

        assertTrue(isCurrent(arrangement));
    }

    @Test
    void equipmentCapacityChangesInvalidateArrangement() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        jdbcTemplate.update("""
                UPDATE equipment_specifications
                SET rated_payload_capacity_grams = ?
                WHERE equipment_id = ?
                """,
                8_000_000L,
                equipmentId
        );

        assertFalse(isCurrent(arrangement));

        var regenerated = generateA();

        assertEquals("VALID", regenerated.status());

        assertEquals(
                8_000_000L,
                payload(regenerated)
                        .path("availablePayloadGrams")
                        .asLong()
        );

        assertEquals(
                1_000_000L,
                payload(regenerated)
                        .path("remainingPayloadGrams")
                        .asLong()
        );

        assertTrue(isCurrent(regenerated));
    }

    @Test
    void cargoSpaceGeometryChangesInvalidateArrangement() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        jdbcTemplate.update("""
                UPDATE equipment_cargo_spaces
                SET usable_length_mm = ?
                WHERE id = ?
                  AND equipment_id = ?
                """,
                6000L,
                cargoSpaceA,
                equipmentId
        );

        assertFalse(isCurrent(arrangement));

        var regenerated = generateA();

        assertEquals("VALID", regenerated.status());

        JsonNode geometry = objectMapper.readTree(
                regenerated.requestSnapshot()
        ).path("cargoSpaceSpecifications");

        assertEquals(
                6000L,
                geometry.path("usableLengthMm").asLong()
        );

        assertTrue(isCurrent(regenerated));
    }

    @Test
    void unknownWeightInOtherSpaceInvalidatesArrangement() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        assignCargo(
                planB,
                null,
                2
        );

        assertCargoAUnchanged();

        assertFalse(isCurrent(arrangement));

        var regenerated = generateA();

        assertEquals(
                "INDETERMINATE",
                regenerated.status()
        );

        assertEquals(
                "VALID",
                preview(regenerated)
                        .path("spatialStatus")
                        .asText()
        );

        assertEquals(
                "INDETERMINATE",
                payload(regenerated)
                        .path("status")
                        .asText()
        );

        assertEquals(
                "7000000",
                payload(regenerated)
                        .path("knownWeightGrams")
                        .asText()
        );

        assertTrue(
                payload(regenerated)
                        .path("totalWeightGrams")
                        .isNull()
        );

        assertEquals(
                1L,
                payload(regenerated)
                        .path("unknownWeightLines")
                        .asLong()
        );

        assertEquals(
                4,
                preview(regenerated)
                        .path("placements")
                        .size()
        );

        assertTrue(isCurrent(regenerated));
    }

    @Test
    void catalogWeightChangeInOtherSpaceInvalidatesArrangement() {

        var arrangement = generateA();

        assertTrue(isCurrent(arrangement));

        jdbcTemplate.update("""
                UPDATE cargo
                SET weight_grams = ?,
                    updated_at = ?
                WHERE organization_id = ?
                  AND id = ?
                """,
                1_500_000L,
                Timestamp.from(now),
                organizationId,
                cargoLineB.cargoId()
        );

        assertCargoAUnchanged();

        assertFalse(isCurrent(arrangement));

        var regenerated = generateA();

        assertEquals("VALID", regenerated.status());

        assertEquals(
                "8500000",
                payload(regenerated)
                        .path("totalWeightGrams")
                        .asText()
        );

        assertTrue(isCurrent(regenerated));
    }
}