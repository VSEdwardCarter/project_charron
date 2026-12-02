package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentModificationRecordingService;
import com.charron.api.fleet.application.EquipmentModificationRepository;
import com.charron.api.fleet.domain.EquipmentModification;
import com.charron.api.fleet.domain.EquipmentModificationType;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcEquipmentModificationHistoryTest {

    @Autowired
    private EquipmentModificationRepository repository;

    @Autowired
    private EquipmentModificationRecordingService recordingService;

    @Autowired
    @Qualifier("jdbcTemplate")
    private JdbcTemplate jdbcTemplate;

    @Test
    void retrievesOnlyEquipmentModificationsInEffectiveDateOrder() {

        UUID organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        UUID firstEquipmentId = UUID.randomUUID();
        UUID secondEquipmentId = UUID.randomUUID();

        insertEquipment(
                organizationId,
                firstEquipmentId,
                "History Test Equipment A"
        );

        insertEquipment(
                organizationId,
                secondEquipmentId,
                "History Test Equipment B"
        );

        Instant recordedAt =
                Instant.parse("2026-11-19T18:00:00Z");

        EquipmentModification older = new EquipmentModification(
                UUID.randomUUID(),
                firstEquipmentId,
                null,
                EquipmentModificationType.INSTALLATION,
                "Installed auxiliary lighting",
                Instant.parse("2026-08-01T12:00:00Z"),
                recordedAt
        );

        EquipmentModification newer = new EquipmentModification(
                UUID.randomUUID(),
                firstEquipmentId,
                null,
                EquipmentModificationType.REPLACEMENT,
                "Replaced alternator",
                Instant.parse("2026-10-15T12:00:00Z"),
                recordedAt
        );

        EquipmentModification unrelated = new EquipmentModification(
                UUID.randomUUID(),
                secondEquipmentId,
                null,
                EquipmentModificationType.ALTERATION,
                "Modified cargo storage",
                Instant.parse("2026-09-10T12:00:00Z"),
                recordedAt
        );

        recordingService.record(organizationId, older);
        recordingService.record(organizationId, newer);
        recordingService.record(organizationId, unrelated);

        List<EquipmentModification> history =
                repository.findByEquipmentId(
                        organizationId,
                        firstEquipmentId
                );

        assertEquals(2, history.size());

        assertEquals(newer.id(), history.get(0).id());
        assertEquals(older.id(), history.get(1).id());

        assertTrue(history.stream().allMatch(
                modification ->
                        firstEquipmentId.equals(
                                modification.equipmentId()
                        )
        ));

        assertEquals(
                Instant.parse("2026-08-01T12:00:00Z"),
                history.get(1).effectiveAt()
        );

        assertEquals(recordedAt, history.get(1).recordedAt());

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        assertTrue(
                repository.findByEquipmentId(
                        otherOrganizationId,
                        firstEquipmentId
                ).isEmpty()
        );
    }

    private void insertEquipment(
            UUID organizationId,
            UUID id,
            String name
    ) {

        jdbcTemplate.update("""
                INSERT INTO equipment (
                    organization_id, id, name, category, vin
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                organizationId,
                id,
                name,
                "OTHER",
                null
        );
    }
}