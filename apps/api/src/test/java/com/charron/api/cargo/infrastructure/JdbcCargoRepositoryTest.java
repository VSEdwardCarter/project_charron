package com.charron.api.cargo.infrastructure;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoPackaging;
import com.charron.api.cargo.domain.CargoPackagingType;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoOrientationPolicy;
import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class JdbcCargoRepositoryTest {

    @Autowired
    private JdbcCargoRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID organizationA;

    private UUID organizationB;

    @BeforeEach
    void setUp() {

        organizationA = createOrganization(
                "Cargo Test Organization A"
        );

        organizationB = createOrganization(
                "Cargo Test Organization B"
        );
    }

    @Test
    void insertsAndRetrievesCargoWithCompleteMeasurements() {

        Cargo cargo = createCargo("Test Generator");

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(150000),
                        new Dimensions(1200, 800, 1000)
                )
        );

        repository.insert(organizationA, cargo);

        Cargo restored = repository.findById(
                organizationA,
                cargo.getId()
        ).orElseThrow();

        assertEquals(cargo.getId(), restored.getId());
        assertEquals("Test Generator", restored.getName());
        assertEquals(cargo.getReference(), restored.getReference());
        assertEquals(cargo.getDescription(), restored.getDescription());

        assertEquals(
                150000,
                restored.getMeasurements().weight().grams()
        );

        assertEquals(
                new Dimensions(1200, 800, 1000),
                restored.getMeasurements().dimensions()
        );
    }

    @Test
    void insertsCargoWithoutMeasurements() {

        Cargo cargo = createCargo("Unmeasured Cargo");

        repository.insert(organizationA, cargo);

        Cargo restored = repository.findById(
                organizationA,
                cargo.getId()
        ).orElseThrow();

        assertNull(restored.getMeasurements());

        assertEquals(
                CargoPackaging.unknown(),
                restored.getPackaging()
        );

        assertEquals(
                CargoHandlingConstraints.unknown(),
                restored.getHandlingConstraints()
        );
    }

    @Test
    void insertsCargoWithWeightOnly() {

        Cargo cargo = createCargo("Weight Only");

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(25000),
                        null
                )
        );

        repository.insert(organizationA, cargo);

        Cargo restored = repository.findById(
                organizationA,
                cargo.getId()
        ).orElseThrow();

        assertEquals(
                25000,
                restored.getMeasurements().weight().grams()
        );

        assertNull(
                restored.getMeasurements().dimensions()
        );
    }

    @Test
    void insertsCargoWithDimensionsOnly() {

        Cargo cargo = createCargo("Dimensions Only");

        cargo.setMeasurements(
                new CargoMeasurements(
                        null,
                        new Dimensions(600, 600, 600)
                )
        );

        repository.insert(organizationA, cargo);

        Cargo restored = repository.findById(
                organizationA,
                cargo.getId()
        ).orElseThrow();

        assertNull(restored.getMeasurements().weight());

        assertEquals(
                new Dimensions(600, 600, 600),
                restored.getMeasurements().dimensions()
        );
    }

    @Test
    void returnsEmptyForUnknownCargoId() {

        assertTrue(
                repository.findById(
                        organizationA,
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void findAllIncludesRegisteredCargo() {

        Cargo cargo = createCargo("Catalog Test Cargo");

        repository.insert(organizationA, cargo);

        assertTrue(
                repository.findAll(organizationA)
                        .stream()
                        .anyMatch(item ->
                                item.getId().equals(
                                        cargo.getId()
                                )
                        )
        );
    }

    @Test
    void rejectsZeroWeight() {

        Cargo cargo = createCargo("Invalid Weight");

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(0),
                        null
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.insert(
                        organizationA,
                        cargo
                )
        );

        assertTrue(
                repository.findById(
                        organizationA,
                        cargo.getId()
                ).isEmpty()
        );
    }

    @Test
    void preventsCrossOrganizationCargoRetrieval() {

        Cargo cargoA = createCargo("Organization A Cargo");
        Cargo cargoB = createCargo("Organization B Cargo");

        repository.insert(organizationA, cargoA);
        repository.insert(organizationB, cargoB);

        assertTrue(
                repository.findById(
                        organizationA,
                        cargoA.getId()
                ).isPresent()
        );

        assertTrue(
                repository.findById(
                        organizationB,
                        cargoB.getId()
                ).isPresent()
        );

        assertTrue(
                repository.findById(
                        organizationA,
                        cargoB.getId()
                ).isEmpty()
        );

        assertTrue(
                repository.findById(
                        organizationB,
                        cargoA.getId()
                ).isEmpty()
        );
    }

    @Test
    void isolatesOrganizationCargoListings() {

        Cargo cargoA = createCargo("Organization A Cargo");
        Cargo cargoB = createCargo("Organization B Cargo");

        repository.insert(organizationA, cargoA);
        repository.insert(organizationB, cargoB);

        List<UUID> organizationACargoIds =
                repository.findAll(organizationA)
                        .stream()
                        .map(Cargo::getId)
                        .toList();

        List<UUID> organizationBCargoIds =
                repository.findAll(organizationB)
                        .stream()
                        .map(Cargo::getId)
                        .toList();

        assertEquals(
                List.of(cargoA.getId()),
                organizationACargoIds
        );

        assertEquals(
                List.of(cargoB.getId()),
                organizationBCargoIds
        );
    }

    @Test
    void rejectsCargoForUnknownOrganization() {

        Cargo cargo = createCargo(
                "Unknown Organization Cargo"
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(
                        UUID.randomUUID(),
                        cargo
                )
        );
    }

    @Test
    void preservesPackagingAndHandlingCharacteristics() {

        Cargo cargo = createCargo("Reinforced Crated Equipment");

        cargo.setMeasurements(
                new CargoMeasurements(
                        new Weight(350000),
                        new Dimensions(1200, 800, 1100)
                )
        );

        var packaging = new CargoPackaging(
                CargoPackagingType.CRATED,
                true,
                true
        );

        var handling = new CargoHandlingConstraints(
                true,
                new Weight(500000),
                true,
                CargoOrientationPolicy.FIXED_UPRIGHT
        );

        cargo.setPackaging(packaging);
        cargo.setHandlingConstraints(handling);

        repository.insert(organizationA, cargo);

        Cargo restored = repository.findById(
                organizationA,
                cargo.getId()
        ).orElseThrow();

        assertEquals(packaging, restored.getPackaging());
        assertEquals(handling, restored.getHandlingConstraints());

        Cargo listed = repository.findAll(organizationA)
                .stream()
                .filter(item -> item.getId().equals(cargo.getId()))
                .findFirst()
                .orElseThrow();

        assertEquals(packaging, listed.getPackaging());
        assertEquals(handling, listed.getHandlingConstraints());

        assertTrue(
                repository.findById(
                        organizationB,
                        cargo.getId()
                ).isEmpty()
        );
    }

    private Cargo createCargo(String name) {

        return new Cargo(
                UUID.randomUUID(),
                name,
                "TEST-" + UUID.randomUUID(),
                "Cargo repository integration test"
        );
    }

    private UUID createOrganization(String name) {

        UUID organizationId = UUID.randomUUID();

        jdbcTemplate.update(
                """
                INSERT INTO organizations (
                    id,
                    name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?,
                    ?,
                    'ACTIVE',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                organizationId,
                name
        );

        return organizationId;
    }
}