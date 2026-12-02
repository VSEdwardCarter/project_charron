package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class EquipmentRegistrationServiceTest {

    private static final String TEST_VIN =
            "1HGCM82633A004352";

    @Autowired
    private EquipmentRegistrationService registrationService;

    @Autowired
    @Qualifier("jdbcTemplate")
    private JdbcTemplate jdbcTemplate;

    @Test
    void registersEquipmentAndCompleteVinSnapshot() {

        UUID organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        try {

            Equipment equipment = registrationService.register(
                    organizationId,
                    "Honda Accord Registration Test",
                    EquipmentCategory.OTHER,
                    TEST_VIN
            );

            Integer equipmentCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM equipment
                    WHERE organization_id = ?
                      AND id = ?
                    """,
                    Integer.class,
                    organizationId,
                    equipment.getId()
            );

            Integer snapshotCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM equipment_vin_decodes
                    WHERE equipment_id = ?
                    """,
                    Integer.class,
                    equipment.getId()
            );

            Integer rawRowCount = jdbcTemplate.queryForObject("""
                    SELECT jsonb_array_length(raw_response)
                    FROM equipment_vin_decodes
                    WHERE equipment_id = ?
                    """,
                    Integer.class,
                    equipment.getId()
            );

            assertEquals(1, equipmentCount);
            assertEquals(1, snapshotCount);
            assertEquals(44, rawRowCount);

        } finally {

            cleanup(organizationId);
        }
    }

    @Test
    void doesNotRegisterEquipmentWhenVinDecodeFails() {

        UUID organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        String invalidVin = "INVALIDVIN1234567";

        try {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> registrationService.register(
                            organizationId,
                            "Failed VIN Registration Test",
                            EquipmentCategory.OTHER,
                            invalidVin
                    )
            );

            Integer count = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM equipment
                    WHERE organization_id = ?
                    """,
                    Integer.class,
                    organizationId
            );

            assertEquals(0, count);

        } finally {

            cleanup(organizationId);
        }
    }

    private void cleanup(UUID organizationId) {

        jdbcTemplate.update("""
                DELETE FROM equipment_vin_decodes d
                USING equipment e
                WHERE d.equipment_id = e.id
                  AND e.organization_id = ?
                """,
                organizationId
        );

        jdbcTemplate.update("""
                DELETE FROM equipment
                WHERE organization_id = ?
                """,
                organizationId
        );

        OrganizationTestFixture.delete(
                jdbcTemplate,
                organizationId
        );
    }
}