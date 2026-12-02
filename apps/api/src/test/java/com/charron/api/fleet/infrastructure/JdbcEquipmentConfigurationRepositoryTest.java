package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentConfigurationRepository;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.*;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcEquipmentConfigurationRepositoryTest {

    @Autowired
    private EquipmentRepository equipmentRepository;

    @Autowired
    private EquipmentConfigurationRepository configurationRepository;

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
                new Equipment(equipmentId, name, category, null)
        );

        return equipmentId;
    }

    private EquipmentConfiguration createConfiguration(
            UUID equipmentId,
            String name,
            boolean active
    ) {

        return new EquipmentConfiguration(
                UUID.randomUUID(),
                equipmentId,
                name,
                active
        );
    }

    @Test
    void insertsEquipmentConfiguration() {

        UUID equipmentId = createEquipment(
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Heavy Haul Configuration",
                        true
                );

        configuration.updateWeightAdjustment(
                new ConfigurationWeightAdjustment(750000)
        );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        var stored = jdbcTemplate.queryForMap("""
                SELECT
                    equipment_id,
                    name,
                    active,
                    weight_adjustment_grams
                FROM equipment_configurations
                WHERE id = ?
                """,
                configuration.getId()
        );

        assertEquals(equipmentId, stored.get("equipment_id"));
        assertEquals("Heavy Haul Configuration", stored.get("name"));
        assertEquals(true, stored.get("active"));
        assertEquals(750000L, stored.get("weight_adjustment_grams"));
    }

    @Test
    void retrievesEquipmentConfigurationById() {

        UUID equipmentId = createEquipment(
                "CHARRON Test Trailer",
                EquipmentCategory.TRAILER
        );

        EquipmentConfiguration original =
                createConfiguration(
                        equipmentId,
                        "Lightweight Configuration",
                        false
                );

        original.updateWeightAdjustment(
                new ConfigurationWeightAdjustment(-250000)
        );

        configurationRepository.insert(
                organizationId,
                original
        );

        EquipmentConfiguration retrieved =
                configurationRepository.findById(
                        organizationId,
                        original.getId()
                ).orElseThrow();

        assertEquals(original.getId(), retrieved.getId());
        assertEquals(original.getEquipmentId(), retrieved.getEquipmentId());
        assertEquals(original.getName(), retrieved.getName());
        assertEquals(original.isActive(), retrieved.isActive());
        assertEquals(original.getWeightAdjustment(), retrieved.getWeightAdjustment());
    }

    @Test
    void returnsEmptyWhenConfigurationDoesNotExist() {

        assertTrue(
                configurationRepository.findById(
                        organizationId,
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void insertsConfigurationCapabilitiesIndependentlyOfEquipment() {

        UUID equipmentId = createEquipment(
                "CHARRON Refrigerated Trailer",
                EquipmentCategory.TRAILER
        );

        equipmentRepository.insertCapability(
                organizationId,
                equipmentId,
                EquipmentCapability.CARGO_TRANSPORT
        );

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Refrigerated Configuration",
                        true
                );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.TEMPERATURE_CONTROL
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.ENCLOSED_CARGO
        );

        Integer configurationCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM equipment_configuration_capabilities
                WHERE configuration_id = ?
                """,
                Integer.class,
                configuration.getId()
        );

        assertEquals(2, configurationCount);

        Integer equipmentCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM equipment_capabilities
                WHERE equipment_id = ?
                """,
                Integer.class,
                equipmentId
        );

        assertEquals(1, equipmentCount);
    }

    @Test
    void retrievesConfigurationCapabilitiesById() {

        UUID equipmentId = createEquipment(
                "CHARRON Test Trailer",
                EquipmentCategory.TRAILER
        );

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Refrigerated Configuration",
                        true
                );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.TEMPERATURE_CONTROL
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.ENCLOSED_CARGO
        );

        Set<EquipmentCapability> retrieved =
                configurationRepository.findCapabilitiesByConfigurationId(
                        organizationId,
                        configuration.getId()
                );

        assertEquals(
                Set.of(
                        EquipmentCapability.TEMPERATURE_CONTROL,
                        EquipmentCapability.ENCLOSED_CARGO
                ),
                retrieved
        );

        assertTrue(
                equipmentRepository.findCapabilitiesByEquipmentId(
                        organizationId,
                        equipmentId
                ).isEmpty()
        );
    }

    @Test
    void removesOnlySpecifiedConfigurationCapability() {

        UUID equipmentId = createEquipment(
                "CHARRON Refrigerated Trailer",
                EquipmentCategory.TRAILER
        );

        equipmentRepository.insertCapability(
                organizationId,
                equipmentId,
                EquipmentCapability.CARGO_TRANSPORT
        );

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Refrigerated Configuration",
                        true
                );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.TEMPERATURE_CONTROL
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.ENCLOSED_CARGO
        );

        assertTrue(
                configurationRepository.removeCapability(
                        organizationId,
                        configuration.getId(),
                        EquipmentCapability.TEMPERATURE_CONTROL
                )
        );

        assertEquals(
                Set.of(EquipmentCapability.ENCLOSED_CARGO),
                configurationRepository.findCapabilitiesByConfigurationId(
                        organizationId,
                        configuration.getId()
                )
        );

        assertEquals(
                Set.of(EquipmentCapability.CARGO_TRANSPORT),
                equipmentRepository.findCapabilitiesByEquipmentId(
                        organizationId,
                        equipmentId
                )
        );

        assertFalse(
                configurationRepository.removeCapability(
                        organizationId,
                        configuration.getId(),
                        EquipmentCapability.TEMPERATURE_CONTROL
                )
        );
    }

    @Test
    void updatesConfigurationNameAndActiveStatus() {

        UUID equipmentId = createEquipment(
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Original Configuration",
                        false
                );

        configuration.updateWeightAdjustment(
                new ConfigurationWeightAdjustment(500000)
        );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        configuration.setName("Updated Heavy Haul Configuration");
        configuration.activate();

        assertTrue(
                configurationRepository.updateDetails(
                        organizationId,
                        configuration
                )
        );

        EquipmentConfiguration retrieved =
                configurationRepository.findById(
                        organizationId,
                        configuration.getId()
                ).orElseThrow();

        assertEquals(
                "Updated Heavy Haul Configuration",
                retrieved.getName()
        );

        assertTrue(retrieved.isActive());

        assertEquals(
                new ConfigurationWeightAdjustment(500000),
                retrieved.getWeightAdjustment()
        );
    }

    @Test
    void updatesAndRemovesConfigurationWeightAdjustment() {

        UUID equipmentId = createEquipment(
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Heavy Haul Configuration",
                        true
                );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        configuration.updateWeightAdjustment(
                new ConfigurationWeightAdjustment(750000)
        );

        assertTrue(
                configurationRepository.updateWeightAdjustment(
                        organizationId,
                        configuration
                )
        );

        assertEquals(
                new ConfigurationWeightAdjustment(750000),
                configurationRepository.findById(
                        organizationId,
                        configuration.getId()
                ).orElseThrow().getWeightAdjustment()
        );

        configuration.updateWeightAdjustment(
                new ConfigurationWeightAdjustment(-250000)
        );

        assertTrue(
                configurationRepository.updateWeightAdjustment(
                        organizationId,
                        configuration
                )
        );

        assertEquals(
                new ConfigurationWeightAdjustment(-250000),
                configurationRepository.findById(
                        organizationId,
                        configuration.getId()
                ).orElseThrow().getWeightAdjustment()
        );

        configuration.removeWeightAdjustment();

        assertTrue(
                configurationRepository.updateWeightAdjustment(
                        organizationId,
                        configuration
                )
        );

        EquipmentConfiguration retrieved =
                configurationRepository.findById(
                        organizationId,
                        configuration.getId()
                ).orElseThrow();

        assertNull(retrieved.getWeightAdjustment());
        assertEquals("Heavy Haul Configuration", retrieved.getName());
        assertTrue(retrieved.isActive());
    }

    @Test
    void retrievesConfigurationsForEquipment() {

        UUID equipmentId = createEquipment(
                "Configuration List Test Tractor",
                EquipmentCategory.TRACTOR
        );

        UUID otherEquipmentId = createEquipment(
                "Other Test Tractor",
                EquipmentCategory.TRACTOR
        );

        EquipmentConfiguration standard =
                createConfiguration(equipmentId, "Standard", true);

        EquipmentConfiguration heavyCargo =
                createConfiguration(equipmentId, "Heavy Cargo", false);

        EquipmentConfiguration unrelated =
                createConfiguration(otherEquipmentId, "Unrelated", true);

        configurationRepository.insert(organizationId, standard);
        configurationRepository.insert(organizationId, heavyCargo);
        configurationRepository.insert(organizationId, unrelated);

        var results = configurationRepository.findByEquipmentId(
                organizationId,
                equipmentId
        );

        assertEquals(2, results.size());
        assertEquals("Heavy Cargo", results.get(0).getName());
        assertEquals("Standard", results.get(1).getName());

        assertEquals(equipmentId, results.get(0).getEquipmentId());
        assertEquals(equipmentId, results.get(1).getEquipmentId());
    }

    @Test
    void preventsCrossOrganizationConfigurationAccess() {

        UUID equipmentId = createEquipment(
                "Organization A Tractor",
                EquipmentCategory.TRACTOR
        );

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        EquipmentConfiguration configuration =
                createConfiguration(
                        equipmentId,
                        "Protected Configuration",
                        true
                );

        configurationRepository.insert(
                organizationId,
                configuration
        );

        configurationRepository.insertCapability(
                organizationId,
                configuration.getId(),
                EquipmentCapability.TOWING
        );

        assertTrue(
                configurationRepository.findById(
                        otherOrganizationId,
                        configuration.getId()
                ).isEmpty()
        );

        assertTrue(
                configurationRepository.findByEquipmentId(
                        otherOrganizationId,
                        equipmentId
                ).isEmpty()
        );

        assertTrue(
                configurationRepository.findCapabilitiesByConfigurationId(
                        otherOrganizationId,
                        configuration.getId()
                ).isEmpty()
        );

        assertFalse(
                configurationRepository.removeCapability(
                        otherOrganizationId,
                        configuration.getId(),
                        EquipmentCapability.TOWING
                )
        );

        configuration.setName("Unauthorized Change");

        assertFalse(
                configurationRepository.updateDetails(
                        otherOrganizationId,
                        configuration
                )
        );

        configuration.updateWeightAdjustment(
                new ConfigurationWeightAdjustment(500000)
        );

        assertFalse(
                configurationRepository.updateWeightAdjustment(
                        otherOrganizationId,
                        configuration
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> configurationRepository.insertCapability(
                        otherOrganizationId,
                        configuration.getId(),
                        EquipmentCapability.CARGO_TRANSPORT
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> configurationRepository.insert(
                        otherOrganizationId,
                        createConfiguration(
                                equipmentId,
                                "Unauthorized Configuration",
                                true
                        )
                )
        );

        EquipmentConfiguration retrieved =
                configurationRepository.findById(
                        organizationId,
                        configuration.getId()
                ).orElseThrow();

        assertEquals("Protected Configuration", retrieved.getName());
        assertNull(retrieved.getWeightAdjustment());

        assertEquals(
                Set.of(EquipmentCapability.TOWING),
                configurationRepository.findCapabilitiesByConfigurationId(
                        organizationId,
                        configuration.getId()
                )
        );
    }
}