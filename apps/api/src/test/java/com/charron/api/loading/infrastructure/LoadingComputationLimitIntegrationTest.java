package com.charron.api.loading.infrastructure;

import com.charron.api.loading.application.LoadingPlanArrangementGenerationService;
import com.charron.api.loading.application.LoadingPlanArrangementFreshnessService;
import com.charron.api.loading.application.LoadingPlanArrangementService;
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

@SpringBootTest(properties = {
        "charron.loading.max-modeled-units=5",
        "charron.loading.max-computation-work=10"
})
@Transactional
class LoadingComputationLimitIntegrationTest {

    @Autowired
    private LoadingPlanArrangementGenerationService generationService;

    @Autowired
    private LoadingPlanArrangementService arrangementService;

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
    private UUID cargoSpaceId;
    private UUID planId;
    private UUID cargoId;

    private LoadingPlanCargo cargoLine;

    private Instant now;

    @BeforeEach
    void setUp() {

        now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        movementId = UUID.randomUUID();
        equipmentId = UUID.randomUUID();
        cargoSpaceId = UUID.randomUUID();
        planId = UUID.randomUUID();
        cargoId = UUID.randomUUID();

        createMovement();
        createEquipment();
        registerEquipmentSpecifications();
        assignEquipmentToMovement();
        createCargoSpace();
        createLoadingPlan();
        createCargo();

        cargoLine = LoadingPlanCargo.create(
                planId,
                cargoId,
                2
        );

        cargoRepository.insert(
                organizationId,
                cargoLine
        );
    }

    private void createMovement() {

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
                movementId,
                "COMPUTATION-LIMIT-" + movementId,
                "Denver, CO",
                "Dallas, TX",
                Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                "PLANNED",
                Timestamp.from(now),
                Timestamp.from(now)
        );
    }

    private void createEquipment() {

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
                equipmentId,
                "Computation Limit Test Trailer",
                "TRAILER"
        );
    }

    private void registerEquipmentSpecifications() {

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
                equipmentId,
                15000L,
                2500L,
                3000L,
                true,
                5_000_000L,
                15_000_000L,
                10_000_000L
        );
    }

    private void assignEquipmentToMovement() {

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
                equipmentId,
                "CARGO_CARRIER",
                Timestamp.from(now)
        );
    }

    private void createCargoSpace() {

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
                cargoSpaceId,
                equipmentId,
                "Computation Limit Test Space",
                "ENCLOSED",
                7000L,
                2400L,
                2500L
        );
    }

    private void createLoadingPlan() {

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
                planId,
                movementId,
                equipmentId,
                cargoSpaceId,
                Timestamp.from(now),
                Timestamp.from(now)
        );
    }

    private void createCargo() {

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
                cargoId,
                "Computation Limit Test Cargo",
                "COMPUTATION-LIMIT-" + cargoId,
                "Computational safeguard integration test",
                1_000_000L,
                100L,
                100L,
                100L,
                Timestamp.from(now),
                Timestamp.from(now)
        );
    }

    private void changeQuantity(int quantity) {

        cargoLine = cargoLine.withQuantity(quantity);

        cargoRepository.updateQuantity(
                organizationId,
                cargoLine
        );
    }

    private LoadingPlanArrangement generate() {

        return generationService.generateAndSave(
                organizationId,
                planId
        );
    }

    private LoadingPlanArrangement retrieve() {

        return arrangementService.findByLoadingPlanId(
                organizationId,
                planId
        ).orElseThrow();
    }

    private JsonNode preview(
            LoadingPlanArrangement arrangement
    ) {

        return objectMapper.readTree(
                arrangement.previewSnapshot()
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

    private void assertPersistedIndeterminate(
            LoadingPlanArrangement arrangement,
            String expectedReason
    ) {

        assertEquals(
                "INDETERMINATE",
                arrangement.status()
        );

        var stored = retrieve();

        assertEquals(
                "INDETERMINATE",
                stored.status()
        );

        var snapshot = preview(stored);

        assertEquals(
                "INDETERMINATE",
                snapshot.path("status").asText()
        );

        assertEquals(
                "INDETERMINATE",
                snapshot.path("spatialStatus").asText()
        );

        assertEquals(
                "FEASIBLE",
                snapshot.path("payloadFeasibility")
                        .path("status")
                        .asText()
        );

        assertTrue(
                snapshot.path("placements").isArray()
        );

        assertTrue(
                snapshot.path("placements").isEmpty()
        );

        assertTrue(
                snapshot.path("reason")
                        .asText()
                        .contains(expectedReason),
                snapshot.path("reason").asText()
        );

        assertEquals(
                preview(arrangement),
                snapshot
        );

        assertEquals(
                objectMapper.readTree(
                        arrangement.requestSnapshot()
                ),
                objectMapper.readTree(
                        stored.requestSnapshot()
                )
        );
    }

    @Test
    void persistsValidArrangementWithinConfiguredLimits() {

        var arrangement = generate();

        assertEquals("VALID", arrangement.status());

        var stored = retrieve();

        assertEquals("VALID", stored.status());

        assertEquals(
                2,
                preview(stored)
                        .path("placements")
                        .size()
        );

        assertTrue(isCurrent(stored));
    }

    @Test
    void persistsWorkExhaustionDuringGeneration() {

        changeQuantity(5);

        var arrangement = generate();

        assertPersistedIndeterminate(
                arrangement,
                "Placement computational work budget exhausted"
        );
    }

    @Test
    void persistsWorkExhaustionDuringIndependentValidation() {

        changeQuantity(4);

        var arrangement = generate();

        assertPersistedIndeterminate(
                arrangement,
                "Placement computational work budget exhausted"
        );
    }

    @Test
    void persistsModeledQuantityLimitExhaustion() {

        changeQuantity(6);

        var arrangement = generate();

        assertPersistedIndeterminate(
                arrangement,
                "Placement modeling limit exceeded"
        );
    }

    @Test
    void replacesPreviouslyValidArrangementWithoutPartialPlacements() {

        var original = generate();

        assertEquals("VALID", original.status());

        assertTrue(isCurrent(original));

        changeQuantity(4);

        assertFalse(isCurrent(original));

        var exhausted = generate();

        assertPersistedIndeterminate(
                exhausted,
                "Placement computational work budget exhausted"
        );

        assertEquals(
                original.savedAt(),
                retrieve().savedAt()
        );
    }

    @Test
    void recoversAfterComputationalWorkIsReduced() {

        changeQuantity(4);

        var exhausted = generate();

        assertPersistedIndeterminate(
                exhausted,
                "Placement computational work budget exhausted"
        );

        changeQuantity(2);

        assertFalse(isCurrent(exhausted));

        var recovered = generate();

        assertEquals("VALID", recovered.status());

        var stored = retrieve();

        assertEquals("VALID", stored.status());

        assertEquals(
                2,
                preview(stored)
                        .path("placements")
                        .size()
        );

        assertEquals(
                exhausted.savedAt(),
                stored.savedAt()
        );

        assertTrue(isCurrent(stored));
    }
}