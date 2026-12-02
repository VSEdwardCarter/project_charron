package com.charron.api.loading.infrastructure;

import com.charron.api.loading.domain.LoadingPlanCargo;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcLoadingPlanCargoRepositoryTest {

    @Autowired
    private JdbcLoadingPlanCargoRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID organizationId;
    private UUID loadingPlanId;
    private UUID cargoId;

    @BeforeEach
    void setUp() {

        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        UUID movementId = UUID.randomUUID();
        UUID equipmentId = UUID.randomUUID();
        UUID cargoSpaceId = UUID.randomUUID();

        loadingPlanId = UUID.randomUUID();
        cargoId = UUID.randomUUID();

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        jdbcTemplate.update("""
                INSERT INTO movements (
                    organization_id,
                    id, reference, origin, destination,
                    planned_departure, planned_arrival,
                    status, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                movementId,
                "CARGO-TEST-" + movementId,
                "Denver, CO",
                "Dallas, TX",
                Timestamp.from(now.plus(1, ChronoUnit.DAYS)),
                Timestamp.from(now.plus(2, ChronoUnit.DAYS)),
                "PLANNED",
                Timestamp.from(now),
                Timestamp.from(now)
        );

        jdbcTemplate.update("""
                INSERT INTO equipment (
                    organization_id, id, name, category
                )
                VALUES (?, ?, ?, ?)
                """,
                organizationId,
                equipmentId,
                "Test Cargo Trailer",
                "TRAILER"
        );

        jdbcTemplate.update("""
                INSERT INTO equipment_cargo_spaces (
                    id, equipment_id, name, space_type,
                    usable_length_mm, usable_width_mm,
                    usable_height_mm
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                cargoSpaceId,
                equipmentId,
                "Main Cargo Compartment",
                "ENCLOSED",
                7000L,
                2400L,
                2500L
        );

        jdbcTemplate.update("""
                INSERT INTO loading_plans (
                    organization_id,
                    id, movement_id, equipment_id,
                    cargo_space_id, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                loadingPlanId,
                movementId,
                equipmentId,
                cargoSpaceId,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        jdbcTemplate.update("""
                INSERT INTO cargo (
                    organization_id,
                    id, name, reference, description,
                    weight_grams, length_mm, width_mm,
                    height_mm, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                organizationId,
                cargoId,
                "Test Pallet",
                "PALLET-" + cargoId,
                "Integration test cargo",
                500000L,
                1200L,
                1000L,
                1500L,
                Timestamp.from(now),
                Timestamp.from(now)
        );
    }

    private LoadingPlanCargo newCargoLine(int quantity) {
        return LoadingPlanCargo.create(
                loadingPlanId,
                cargoId,
                quantity
        );
    }

    @Test
    void insertsCargoLine() {

        LoadingPlanCargo line = newCargoLine(3);

        repository.insert(organizationId, line);

        assertTrue(
                repository.findById(
                        organizationId, line.id()
                ).isPresent()
        );
    }

    @Test
    void retrievesCargoLineById() {

        LoadingPlanCargo line = newCargoLine(3);

        repository.insert(organizationId, line);

        LoadingPlanCargo found =
                repository.findById(
                        organizationId, line.id()
                ).orElseThrow();

        assertEquals(line, found);
    }

    @Test
    void listsCargoForLoadingPlan() {

        LoadingPlanCargo line = newCargoLine(3);

        repository.insert(organizationId, line);

        var results =
                repository.findByLoadingPlanId(
                        organizationId, loadingPlanId
                );

        assertEquals(1, results.size());
        assertEquals(line, results.getFirst());
    }

    @Test
    void detectsExistingCargoAssignment() {

        assertFalse(
                repository.existsByLoadingPlanAndCargo(
                        organizationId,
                        loadingPlanId,
                        cargoId
                )
        );

        repository.insert(
                organizationId,
                newCargoLine(3)
        );

        assertTrue(
                repository.existsByLoadingPlanAndCargo(
                        organizationId,
                        loadingPlanId,
                        cargoId
                )
        );
    }

    @Test
    void updatesCargoQuantity() {

        LoadingPlanCargo original = newCargoLine(2);

        repository.insert(organizationId, original);

        LoadingPlanCargo updated =
                original.withQuantity(5);

        repository.updateQuantity(
                organizationId, updated
        );

        LoadingPlanCargo found =
                repository.findById(
                        organizationId, original.id()
                ).orElseThrow();

        assertEquals(5, found.quantity());
        assertEquals(original.id(), found.id());
        assertEquals(original.createdAt(), found.createdAt());
    }

    @Test
    void deletesCargoLine() {

        LoadingPlanCargo line = newCargoLine(3);

        repository.insert(organizationId, line);

        repository.deleteById(
                organizationId, line.id()
        );

        assertTrue(
                repository.findById(
                        organizationId, line.id()
                ).isEmpty()
        );
    }

    @Test
    void rejectsDuplicateCargoAssignment() {

        repository.insert(
                organizationId,
                newCargoLine(2)
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(
                        organizationId,
                        newCargoLine(4)
                )
        );
    }

    @Test
    void rejectsUnknownCatalogCargo() {

        LoadingPlanCargo invalid = LoadingPlanCargo.create(
                loadingPlanId,
                UUID.randomUUID(),
                1
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(
                        organizationId, invalid
                )
        );
    }

    @Test
    void returnsEmptyForUnknownCargoLine() {

        assertTrue(
                repository.findById(
                        organizationId,
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void preventsCrossOrganizationCargoAccess() {

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        LoadingPlanCargo line = newCargoLine(3);

        repository.insert(organizationId, line);

        assertTrue(
                repository.findById(
                        otherOrganizationId,
                        line.id()
                ).isEmpty()
        );

        assertTrue(
                repository.findByLoadingPlanId(
                        otherOrganizationId,
                        loadingPlanId
                ).isEmpty()
        );

        assertFalse(
                repository.existsByLoadingPlanAndCargo(
                        otherOrganizationId,
                        loadingPlanId,
                        cargoId
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> repository.updateQuantity(
                        otherOrganizationId,
                        line.withQuantity(10)
                )
        );

        repository.deleteById(
                otherOrganizationId,
                line.id()
        );

        assertEquals(
                line,
                repository.findById(
                        organizationId,
                        line.id()
                ).orElseThrow()
        );
    }

    @Test
    void rejectsCrossOrganizationCargoAssignment() {

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(
                        otherOrganizationId,
                        newCargoLine(3)
                )
        );
    }
}