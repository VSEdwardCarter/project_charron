package com.charron.api.fleet.infrastructure;

import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.*;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcEquipmentRepositoryTest {

    @Autowired
    private EquipmentRepository repository;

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

        UUID id = UUID.randomUUID();

        repository.insertIdentity(
                organizationId,
                new Equipment(id, name, category, null)
        );

        return id;
    }

    @Test
    void insertsEquipmentIdentity() {

        UUID id = createEquipment(
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM equipment
                WHERE organization_id = ?
                  AND id = ?
                """,
                Integer.class,
                organizationId,
                id
        );

        assertEquals(1, count);
    }

    @Test
    void retrievesEquipmentIdentityById() {

        UUID id = UUID.randomUUID();

        Equipment original = new Equipment(
                id,
                "CHARRON Test Trailer",
                EquipmentCategory.TRAILER,
                "1HGCM82633A004352"
        );

        repository.insertIdentity(organizationId, original);

        Equipment retrieved = repository.findIdentityById(
                organizationId,
                id
        ).orElseThrow();

        assertEquals(original.getId(), retrieved.getId());
        assertEquals(original.getName(), retrieved.getName());
        assertEquals(original.getCategory(), retrieved.getCategory());
        assertEquals(original.getVin(), retrieved.getVin());
    }

    @Test
    void returnsEmptyWhenEquipmentDoesNotExist() {

        assertTrue(
                repository.findIdentityById(
                        organizationId,
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void retrievesEquipmentWithoutVin() {

        UUID id = createEquipment(
                "CHARRON Warehouse Forklift",
                EquipmentCategory.MATERIAL_HANDLING
        );

        Equipment retrieved = repository.findIdentityById(
                organizationId,
                id
        ).orElseThrow();

        assertEquals(id, retrieved.getId());
        assertNull(retrieved.getVin());
    }

    @Test
    void insertsEquipmentSpecifications() {

        UUID id = createEquipment(
                "CHARRON Test Trailer",
                EquipmentCategory.TRAILER
        );

        EquipmentSpecifications specifications =
                new EquipmentSpecifications(
                        new Dimensions(12000, 2500, 4000),
                        new WeightSpecifications(
                                new Weight(5000000),
                                new Weight(15000000),
                                new Weight(10000000)
                        )
                );

        repository.insertSpecifications(
                organizationId,
                id,
                specifications
        );

        var stored = jdbcTemplate.queryForMap("""
                SELECT
                    length_mm,
                    width_mm,
                    height_mm,
                    weight_specifications_present,
                    empty_weight_grams,
                    gross_weight_rating_grams,
                    rated_payload_capacity_grams
                FROM equipment_specifications
                WHERE equipment_id = ?
                """,
                id
        );

        assertEquals(12000L, stored.get("length_mm"));
        assertEquals(2500L, stored.get("width_mm"));
        assertEquals(4000L, stored.get("height_mm"));
        assertEquals(true, stored.get("weight_specifications_present"));
        assertEquals(5000000L, stored.get("empty_weight_grams"));
        assertEquals(15000000L, stored.get("gross_weight_rating_grams"));
        assertEquals(10000000L, stored.get("rated_payload_capacity_grams"));
    }

    @Test
    void retrievesEquipmentSpecificationsById() {

        UUID id = createEquipment(
                "CHARRON Test Container",
                EquipmentCategory.CONTAINER
        );

        EquipmentSpecifications original =
                new EquipmentSpecifications(
                        new Dimensions(6000, 2400, 2600),
                        new WeightSpecifications(
                                new Weight(2200000),
                                new Weight(30000000),
                                null
                        )
                );

        repository.insertSpecifications(
                organizationId,
                id,
                original
        );

        EquipmentSpecifications retrieved =
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow();

        assertEquals(original, retrieved);
    }

    @Test
    void retrievesSpecificationsWithoutDimensions() {

        UUID id = createEquipment(
                "CHARRON Forklift",
                EquipmentCategory.MATERIAL_HANDLING
        );

        EquipmentSpecifications original =
                new EquipmentSpecifications(
                        null,
                        new WeightSpecifications(
                                new Weight(4500000),
                                new Weight(6500000),
                                null
                        )
                );

        repository.insertSpecifications(
                organizationId,
                id,
                original
        );

        EquipmentSpecifications retrieved =
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow();

        assertEquals(original, retrieved);
        assertNull(retrieved.exteriorDimensions());
    }

    @Test
    void retrievesSpecificationsWithoutWeights() {

        UUID id = createEquipment(
                "CHARRON Container",
                EquipmentCategory.CONTAINER
        );

        EquipmentSpecifications original =
                new EquipmentSpecifications(
                        new Dimensions(6000, 2400, 2600),
                        null
                );

        repository.insertSpecifications(
                organizationId,
                id,
                original
        );

        EquipmentSpecifications retrieved =
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow();

        assertEquals(original, retrieved);
        assertNull(retrieved.weightSpecifications());
    }

    @Test
    void preservesPresentButUnknownWeightSpecifications() {

        UUID id = createEquipment(
                "CHARRON Specialized Equipment",
                EquipmentCategory.SPECIALIZED
        );

        EquipmentSpecifications original =
                new EquipmentSpecifications(
                        null,
                        new WeightSpecifications(null, null, null)
                );

        repository.insertSpecifications(
                organizationId,
                id,
                original
        );

        EquipmentSpecifications retrieved =
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow();

        assertEquals(original, retrieved);
        assertNull(retrieved.exteriorDimensions());
        assertNotNull(retrieved.weightSpecifications());
        assertNull(retrieved.weightSpecifications().emptyWeight());
        assertNull(retrieved.weightSpecifications().grossWeightRating());
        assertNull(retrieved.weightSpecifications().ratedPayloadCapacity());
    }

    @Test
    void insertsMultipleCapabilitiesAndRejectsDuplicates() {

        UUID id = createEquipment(
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.PROPULSION
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.TOWING
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.CARGO_TRANSPORT
        );

        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM equipment_capabilities
                WHERE equipment_id = ?
                """,
                Integer.class,
                id
        );

        assertEquals(3, count);

        assertThrows(
                DuplicateKeyException.class,
                () -> repository.insertCapability(
                        organizationId,
                        id,
                        EquipmentCapability.TOWING
                )
        );
    }

    @Test
    void retrievesEquipmentCapabilitiesById() {

        UUID id = createEquipment(
                "CHARRON Refrigerated Trailer",
                EquipmentCategory.TRAILER
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.CARGO_TRANSPORT
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.ENCLOSED_CARGO
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.TEMPERATURE_CONTROL
        );

        Set<EquipmentCapability> retrieved =
                repository.findCapabilitiesByEquipmentId(
                        organizationId,
                        id
                );

        assertEquals(
                Set.of(
                        EquipmentCapability.CARGO_TRANSPORT,
                        EquipmentCapability.ENCLOSED_CARGO,
                        EquipmentCapability.TEMPERATURE_CONTROL
                ),
                retrieved
        );
    }

    @Test
    void removesOnlyTheSpecifiedEquipmentCapability() {

        UUID id = createEquipment(
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.PROPULSION
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.TOWING
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.CARGO_TRANSPORT
        );

        assertTrue(
                repository.removeCapability(
                        organizationId,
                        id,
                        EquipmentCapability.TOWING
                )
        );

        assertEquals(
                Set.of(
                        EquipmentCapability.PROPULSION,
                        EquipmentCapability.CARGO_TRANSPORT
                ),
                repository.findCapabilitiesByEquipmentId(
                        organizationId,
                        id
                )
        );

        assertFalse(
                repository.removeCapability(
                        organizationId,
                        id,
                        EquipmentCapability.TOWING
                )
        );
    }

    @Test
    void retrievesEquipmentIdentitiesForFleetList() {

        UUID firstId = createEquipment(
                "CHARRON Alpha Tractor",
                EquipmentCategory.TRACTOR
        );

        UUID secondId = createEquipment(
                "CHARRON Bravo Trailer",
                EquipmentCategory.TRAILER
        );

        List<Equipment> equipment =
                repository.findAllIdentities(organizationId);

        assertEquals(2, equipment.size());

        Equipment first = equipment.get(0);
        Equipment second = equipment.get(1);

        assertEquals(firstId, first.getId());
        assertEquals(secondId, second.getId());

        assertEquals("CHARRON Alpha Tractor", first.getName());
        assertEquals(EquipmentCategory.TRACTOR, first.getCategory());

        assertEquals("CHARRON Bravo Trailer", second.getName());
        assertEquals(EquipmentCategory.TRAILER, second.getCategory());
    }

    @Test
    void savesAndReplacesEquipmentSpecifications() {

        UUID id = createEquipment(
                "CHARRON Specifications Test Trailer",
                EquipmentCategory.TRAILER
        );

        EquipmentSpecifications initial =
                new EquipmentSpecifications(
                        new Dimensions(12000, 2500, 4000),
                        new WeightSpecifications(
                                new Weight(5000000),
                                new Weight(15000000),
                                new Weight(10000000)
                        )
                );

        repository.saveSpecifications(
                organizationId,
                id,
                initial
        );

        assertEquals(
                initial,
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow()
        );

        EquipmentSpecifications replacement =
                new EquipmentSpecifications(
                        new Dimensions(13000, 2600, 4200),
                        new WeightSpecifications(
                                new Weight(6000000),
                                new Weight(16000000),
                                new Weight(9000000)
                        )
                );

        repository.saveSpecifications(
                organizationId,
                id,
                replacement
        );

        assertEquals(
                replacement,
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow()
        );
    }

    @Test
    void isolatesEquipmentIdentitiesByOrganization() {

        UUID firstId = createEquipment(
                "Organization A Tractor",
                EquipmentCategory.TRACTOR
        );

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        UUID secondId = UUID.randomUUID();

        repository.insertIdentity(
                otherOrganizationId,
                new Equipment(
                        secondId,
                        "Organization B Trailer",
                        EquipmentCategory.TRAILER,
                        null
                )
        );

        assertTrue(
                repository.findIdentityById(
                        organizationId,
                        secondId
                ).isEmpty()
        );

        assertTrue(
                repository.findIdentityById(
                        otherOrganizationId,
                        firstId
                ).isEmpty()
        );

        assertEquals(
                List.of(firstId),
                repository.findAllIdentities(organizationId)
                        .stream()
                        .map(Equipment::getId)
                        .toList()
        );

        assertEquals(
                List.of(secondId),
                repository.findAllIdentities(otherOrganizationId)
                        .stream()
                        .map(Equipment::getId)
                        .toList()
        );
    }

    @Test
    void preventsCrossOrganizationSpecificationAndCapabilityAccess() {

        UUID id = createEquipment(
                "Organization A Trailer",
                EquipmentCategory.TRAILER
        );

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        EquipmentSpecifications specifications =
                new EquipmentSpecifications(
                        new Dimensions(12000, 2500, 4000),
                        null
                );

        repository.insertSpecifications(
                organizationId,
                id,
                specifications
        );

        repository.insertCapability(
                organizationId,
                id,
                EquipmentCapability.CARGO_TRANSPORT
        );

        assertTrue(
                repository.findSpecificationsByEquipmentId(
                        otherOrganizationId,
                        id
                ).isEmpty()
        );

        assertTrue(
                repository.findCapabilitiesByEquipmentId(
                        otherOrganizationId,
                        id
                ).isEmpty()
        );

        assertThrows(
                IllegalStateException.class,
                () -> repository.saveSpecifications(
                        otherOrganizationId,
                        id,
                        new EquipmentSpecifications(
                                new Dimensions(6000, 2000, 2000),
                                null
                        )
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> repository.insertCapability(
                        otherOrganizationId,
                        id,
                        EquipmentCapability.TOWING
                )
        );

        assertFalse(
                repository.removeCapability(
                        otherOrganizationId,
                        id,
                        EquipmentCapability.CARGO_TRANSPORT
                )
        );

        assertEquals(
                specifications,
                repository.findSpecificationsByEquipmentId(
                        organizationId,
                        id
                ).orElseThrow()
        );

        assertEquals(
                Set.of(EquipmentCapability.CARGO_TRANSPORT),
                repository.findCapabilitiesByEquipmentId(
                        organizationId,
                        id
                )
        );
    }
}