package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.*;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Transactional
class EquipmentModificationRecordingServiceTest {

    @Autowired
    private EquipmentRepository equipmentRepository;

    @MockitoSpyBean
    private EquipmentModificationRepository modificationRepository;

    @Autowired
    private EquipmentModificationRecordingService recordingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID organizationId;

    private static final Instant EFFECTIVE_AT =
            Instant.parse("2026-11-10T10:00:00Z");

    private static final Instant RECORDED_AT =
            Instant.parse("2026-11-14T15:30:00Z");

    @BeforeEach
    void createOrganization() {
        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);
    }

    private UUID createEquipment() {

        UUID equipmentId = UUID.randomUUID();

        equipmentRepository.insertIdentity(
                organizationId,
                new Equipment(
                        equipmentId,
                        "CHARRON Test Trailer",
                        EquipmentCategory.TRAILER,
                        null
                )
        );

        return equipmentId;
    }

    private EquipmentModification createModification(
            UUID equipmentId
    ) {

        return new EquipmentModification(
                UUID.randomUUID(),
                equipmentId,
                null,
                EquipmentModificationType.INSTALLATION,
                "Installed hydraulic liftgate",
                EFFECTIVE_AT,
                RECORDED_AT
        );
    }

    @Test
    void recordsModificationAndInitialEventTogether() {

        UUID equipmentId = createEquipment();

        EquipmentModification modification =
                createModification(equipmentId);

        EquipmentModificationEvent event =
                recordingService.record(
                        organizationId,
                        modification
                );

        assertNotNull(event.id());
        assertEquals(modification.id(), event.modificationId());

        assertEquals(
                EquipmentModificationEventType.RECORDED,
                event.type()
        );

        assertEquals(EFFECTIVE_AT, event.effectiveAt());
        assertEquals(RECORDED_AT, event.recordedAt());

        assertEquals(
                modification,
                modificationRepository.findById(
                        organizationId,
                        modification.id()
                ).orElseThrow()
        );

        List<EquipmentModificationEvent> events =
                modificationRepository.findEventsByModificationId(
                        organizationId,
                        modification.id()
                );

        assertEquals(1, events.size());
        assertEquals(event, events.getFirst());
    }

    @Test
    void rejectsAlreadyRemovedModification() {

        UUID equipmentId = createEquipment();

        EquipmentModification modification =
                new EquipmentModification(
                        UUID.randomUUID(),
                        equipmentId,
                        null,
                        EquipmentModificationType.INSTALLATION,
                        "Installed hydraulic liftgate",
                        EFFECTIVE_AT,
                        RECORDED_AT,
                        EFFECTIVE_AT.plusSeconds(86400)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> recordingService.record(
                        organizationId,
                        modification
                )
        );

        assertTrue(
                modificationRepository.findById(
                        organizationId,
                        modification.id()
                ).isEmpty()
        );

        assertTrue(
                modificationRepository.findEventsByModificationId(
                        organizationId,
                        modification.id()
                ).isEmpty()
        );
    }

    @Test
    void rejectsNullModification() {

        assertThrows(
                NullPointerException.class,
                () -> recordingService.record(
                        organizationId,
                        null
                )
        );
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rollsBackModificationWhenEventInsertionFails() {

        UUID equipmentId = createEquipment();

        EquipmentModification modification =
                createModification(equipmentId);

        try {

            doThrow(new IllegalStateException(
                    "Simulated event insertion failure"
            )).when(modificationRepository).insertEvent(
                    eq(organizationId),
                    any(EquipmentModificationEvent.class)
            );

            assertThrows(
                    IllegalStateException.class,
                    () -> recordingService.record(
                            organizationId,
                            modification
                    )
            );

            verify(modificationRepository).insertEvent(
                    eq(organizationId),
                    any(EquipmentModificationEvent.class)
            );

            assertTrue(
                    modificationRepository.findById(
                            organizationId,
                            modification.id()
                    ).isEmpty()
            );

            assertTrue(
                    modificationRepository.findEventsByModificationId(
                            organizationId,
                            modification.id()
                    ).isEmpty()
            );

        } finally {

            jdbcTemplate.update("""
                    DELETE FROM equipment_modification_events
                    WHERE modification_id = ?
                    """,
                    modification.id()
            );

            jdbcTemplate.update("""
                    DELETE FROM equipment_modifications
                    WHERE id = ?
                    """,
                    modification.id()
            );

            jdbcTemplate.update("""
                    DELETE FROM equipment
                    WHERE organization_id = ?
                      AND id = ?
                    """,
                    organizationId,
                    equipmentId
            );

            OrganizationTestFixture.delete(
                    jdbcTemplate,
                    organizationId
            );
        }
    }
}