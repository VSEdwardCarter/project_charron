package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@SpringBootTest
class EquipmentRegistrationRollbackTest {

    private static final String TEST_VIN =
            "1HGCM82633A004352";

    @Autowired
    private EquipmentRegistrationService registrationService;

    @Autowired
    @Qualifier("jdbcTemplate")
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private VinDecodeSnapshotRepository snapshotRepository;

    @Test
    void rollsBackEquipmentWhenSnapshotPersistenceFails() {

        UUID organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        String equipmentName =
                "Rollback Test " + UUID.randomUUID();

        try {

            doThrow(new IllegalStateException(
                    "Simulated VIN snapshot persistence failure"
            )).when(snapshotRepository).save(
                    eq(organizationId),
                    any(),
                    any()
            );

            assertThrows(
                    IllegalStateException.class,
                    () -> registrationService.register(
                            organizationId,
                            equipmentName,
                            EquipmentCategory.OTHER,
                            TEST_VIN
                    )
            );

            verify(snapshotRepository).save(
                    eq(organizationId),
                    any(),
                    any()
            );

            Integer equipmentCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM equipment
                    WHERE organization_id = ?
                      AND name = ?
                    """,
                    Integer.class,
                    organizationId,
                    equipmentName
            );

            assertEquals(0, equipmentCount);

        } finally {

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
}