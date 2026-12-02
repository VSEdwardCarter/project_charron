package com.charron.api.fleet.application;

import com.charron.api.fleet.domain.*;
import com.charron.api.fleet.infrastructure.JdbcEquipmentModificationRepository;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@Transactional
class EquipmentModificationRemovalRollbackTest {

    @Autowired
    private EquipmentModificationRecordingService recordingService;

    @Autowired
    private EquipmentModificationRemovalService removalService;

    @Autowired
    private EquipmentModificationRepository repository;

    @Autowired
    @Qualifier("jdbcTemplate")
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private JdbcEquipmentModificationRepository jdbcRepository;

    @Test
    void rollsBackRemovedAtWhenEventInsertionFails() {

        UUID organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        UUID equipmentId = UUID.randomUUID();
        UUID modificationId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO equipment (
                    organization_id, id, name, category, vin
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                organizationId,
                equipmentId,
                "Removal Rollback Test",
                "OTHER",
                null
        );

        recordingService.record(
                organizationId,
                new EquipmentModification(
                        modificationId,
                        equipmentId,
                        null,
                        EquipmentModificationType.INSTALLATION,
                        "Installed auxiliary lighting",
                        Instant.parse("2026-08-01T12:00:00Z"),
                        Instant.parse("2026-09-01T12:00:00Z")
                )
        );

        doThrow(new IllegalStateException(
                "Simulated lifecycle event failure"
        )).when(jdbcRepository).insertEvent(
                eq(organizationId),
                argThat((EquipmentModificationEvent event) ->
                        event != null
                                && event.type() ==
                                EquipmentModificationEventType.REMOVED
                )
        );

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NESTED
        );

        assertThrows(
                IllegalStateException.class,
                () -> transaction.executeWithoutResult(status ->
                        removalService.remove(
                                organizationId,
                                modificationId,
                                Instant.parse("2026-11-01T12:00:00Z")
                        )
                )
        );

        EquipmentModification modification =
                repository.findById(
                        organizationId,
                        modificationId
                ).orElseThrow();

        assertNull(modification.removedAt());

        var events = repository.findEventsByModificationId(
                organizationId,
                modificationId
        );

        assertEquals(1, events.size());

        assertEquals(
                EquipmentModificationEventType.RECORDED,
                events.getFirst().type()
        );
    }
}