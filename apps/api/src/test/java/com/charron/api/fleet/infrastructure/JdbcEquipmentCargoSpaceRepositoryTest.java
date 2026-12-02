package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.domain.CargoSpaceSpecifications;
import com.charron.api.fleet.domain.CargoSpaceType;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcEquipmentCargoSpaceRepositoryTest {

    @Autowired
    private EquipmentCargoSpaceRepository cargoSpaceRepository;

    @Autowired
    private JdbcEquipmentRepository equipmentRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID organizationId;

    @BeforeEach
    void createOrganization() {
        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);
    }

    private UUID createEquipment(
            String name,
            EquipmentCategory category
    ) {

        UUID equipmentId = UUID.randomUUID();

        equipmentRepository.insertIdentity(
                organizationId,
                new Equipment(
                        equipmentId,
                        name,
                        category,
                        null
                )
        );

        return equipmentId;
    }

    @Test
    void savesAndRetrievesEnclosedTrailerCargoSpace() {

        UUID equipmentId = createEquipment(
                "Test Enclosed Trailer",
                EquipmentCategory.TRAILER
        );

        UUID cargoSpaceId = UUID.randomUUID();

        CargoSpaceSpecifications specifications =
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        7000,
                        2400,
                        2500L
                );

        cargoSpaceRepository.insert(
                organizationId,
                cargoSpaceId,
                equipmentId,
                "Main Cargo Compartment",
                specifications
        );

        var spaces =
                cargoSpaceRepository.findByEquipmentId(
                        organizationId,
                        equipmentId
                );

        assertEquals(1, spaces.size());

        var saved = spaces.getFirst();

        assertEquals(cargoSpaceId, saved.id());
        assertEquals(equipmentId, saved.equipmentId());
        assertEquals("Main Cargo Compartment", saved.name());
        assertEquals(specifications, saved.specifications());
    }

    @Test
    void supportsOpenDeckWithoutDefinedHeight() {

        UUID equipmentId = createEquipment(
                "Test Flatbed Trailer",
                EquipmentCategory.TRAILER
        );

        cargoSpaceRepository.insert(
                organizationId,
                UUID.randomUUID(),
                equipmentId,
                "Flatbed Deck",
                new CargoSpaceSpecifications(
                        CargoSpaceType.OPEN_DECK,
                        12000,
                        2500,
                        null
                )
        );

        var spaces =
                cargoSpaceRepository.findByEquipmentId(
                        organizationId,
                        equipmentId
                );

        assertEquals(1, spaces.size());

        assertEquals(
                CargoSpaceType.OPEN_DECK,
                spaces.getFirst().specifications().type()
        );

        assertNull(
                spaces.getFirst().specifications().usableHeightMm()
        );
    }

    @Test
    void isolatesCargoSpacesByEquipment() {

        UUID firstEquipmentId = createEquipment(
                "Trailer A",
                EquipmentCategory.TRAILER
        );

        UUID secondEquipmentId = createEquipment(
                "Trailer B",
                EquipmentCategory.TRAILER
        );

        cargoSpaceRepository.insert(
                organizationId,
                UUID.randomUUID(),
                firstEquipmentId,
                "Cargo Space A",
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        7000,
                        2400,
                        2500L
                )
        );

        assertEquals(
                1,
                cargoSpaceRepository.findByEquipmentId(
                        organizationId,
                        firstEquipmentId
                ).size()
        );

        assertTrue(
                cargoSpaceRepository.findByEquipmentId(
                        organizationId,
                        secondEquipmentId
                ).isEmpty()
        );
    }

    @Test
    void rejectsMissingCargoSpaceName() {

        UUID equipmentId = createEquipment(
                "Cargo Space Validation Trailer",
                EquipmentCategory.TRAILER
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> cargoSpaceRepository.insert(
                        organizationId,
                        UUID.randomUUID(),
                        equipmentId,
                        " ",
                        new CargoSpaceSpecifications(
                                CargoSpaceType.ENCLOSED,
                                7000,
                                2400,
                                2500L
                        )
                )
        );
    }

    @Test
    void findByIdReturnsEmptyForUnknownCargoSpace() {

        var result = cargoSpaceRepository.findById(
                organizationId,
                UUID.randomUUID()
        );

        assertTrue(result.isEmpty());
    }

    @Test
    void findsCargoSpaceByIdForCargoVan() {

        UUID equipmentId = createEquipment(
                "Test Cargo Van",
                EquipmentCategory.CARGO_VAN
        );

        UUID cargoSpaceId = UUID.randomUUID();

        CargoSpaceSpecifications specifications =
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        3200,
                        1700,
                        1800L
                );

        cargoSpaceRepository.insert(
                organizationId,
                cargoSpaceId,
                equipmentId,
                "Rear Cargo Compartment",
                specifications
        );

        var result = cargoSpaceRepository.findById(
                organizationId,
                cargoSpaceId
        );

        assertTrue(result.isPresent());

        var saved = result.orElseThrow();

        assertAll(
                () -> assertEquals(cargoSpaceId, saved.id()),
                () -> assertEquals(equipmentId, saved.equipmentId()),
                () -> assertEquals(
                        "Rear Cargo Compartment",
                        saved.name()
                ),
                () -> assertEquals(
                        specifications,
                        saved.specifications()
                )
        );
    }

    @Test
    void preventsCrossOrganizationCargoSpaceAccess() {

        UUID equipmentId = createEquipment(
                "Organization A Trailer",
                EquipmentCategory.TRAILER
        );

        UUID cargoSpaceId = UUID.randomUUID();

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        CargoSpaceSpecifications specifications =
                new CargoSpaceSpecifications(
                        CargoSpaceType.ENCLOSED,
                        7000,
                        2400,
                        2500L
                );

        cargoSpaceRepository.insert(
                organizationId,
                cargoSpaceId,
                equipmentId,
                "Protected Cargo Space",
                specifications
        );

        assertTrue(
                cargoSpaceRepository.findById(
                        organizationId,
                        cargoSpaceId
                ).isPresent()
        );

        assertTrue(
                cargoSpaceRepository.findById(
                        otherOrganizationId,
                        cargoSpaceId
                ).isEmpty()
        );

        assertTrue(
                cargoSpaceRepository.findByEquipmentId(
                        otherOrganizationId,
                        equipmentId
                ).isEmpty()
        );

        assertThrows(
                IllegalStateException.class,
                () -> cargoSpaceRepository.insert(
                        otherOrganizationId,
                        UUID.randomUUID(),
                        equipmentId,
                        "Unauthorized Cargo Space",
                        specifications
                )
        );

        assertEquals(
                1,
                cargoSpaceRepository.findByEquipmentId(
                        organizationId,
                        equipmentId
                ).size()
        );
    }
}