package com.charron.api.fleet.infrastructure;

import com.charron.api.fleet.application.EquipmentModificationRepository;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.*;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcEquipmentModificationRepositoryTest {

    private static final Instant EFFECTIVE_AT =
            Instant.parse("2026-11-10T10:00:00Z");

    private static final Instant RECORDED_AT =
            Instant.parse("2026-11-14T15:30:00Z");

    private static final Instant REMOVED_AT =
            Instant.parse("2026-11-15T12:00:00Z");

    private static final Instant REMOVAL_RECORDED_AT =
            Instant.parse("2026-11-18T09:00:00Z");

    @Autowired
    private EquipmentRepository equipmentRepository;

    @Autowired
    private EquipmentModificationRepository modificationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID organizationId;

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

    private EquipmentModification createModification() {

        return new EquipmentModification(
                UUID.randomUUID(),
                createEquipment(),
                null,
                EquipmentModificationType.INSTALLATION,
                "Installed hydraulic liftgate",
                EFFECTIVE_AT,
                RECORDED_AT
        );
    }

    private EquipmentModification insertModification() {

        EquipmentModification modification = createModification();

        modificationRepository.insert(
                organizationId,
                modification
        );

        return modification;
    }

    private EquipmentModificationEvent recordedEvent(
            UUID modificationId
    ) {

        return new EquipmentModificationEvent(
                UUID.randomUUID(),
                modificationId,
                EquipmentModificationEventType.RECORDED,
                EFFECTIVE_AT,
                RECORDED_AT
        );
    }

    private EquipmentModificationEvent removedEvent(
            UUID modificationId
    ) {

        return new EquipmentModificationEvent(
                UUID.randomUUID(),
                modificationId,
                EquipmentModificationEventType.REMOVED,
                REMOVED_AT,
                REMOVAL_RECORDED_AT
        );
    }

    private void insertEvent(EquipmentModificationEvent event) {

        modificationRepository.insertEvent(
                organizationId,
                event
        );
    }

    private List<EquipmentModificationEvent> findEvents(
            UUID modificationId
    ) {

        return modificationRepository.findEventsByModificationId(
                organizationId,
                modificationId
        );
    }

    @Test
    void insertsEquipmentModification() {

        EquipmentModification modification =
                insertModification();

        var stored = jdbcTemplate.queryForMap("""
                SELECT
                    equipment_id,
                    configuration_id,
                    type,
                    description,
                    effective_at,
                    recorded_at,
                    removed_at
                FROM equipment_modifications
                WHERE id = ?
                """,
                modification.id()
        );

        assertEquals(
                modification.equipmentId(),
                stored.get("equipment_id")
        );

        assertNull(stored.get("configuration_id"));

        assertEquals("INSTALLATION", stored.get("type"));

        assertEquals(
                "Installed hydraulic liftgate",
                stored.get("description")
        );

        assertEquals(
                EFFECTIVE_AT,
                ((Timestamp) stored.get("effective_at")).toInstant()
        );

        assertEquals(
                RECORDED_AT,
                ((Timestamp) stored.get("recorded_at")).toInstant()
        );

        assertNull(stored.get("removed_at"));
    }

    @Test
    void retrievesEquipmentModificationById() {

        EquipmentModification original =
                new EquipmentModification(
                        UUID.randomUUID(),
                        createEquipment(),
                        null,
                        EquipmentModificationType.INSTALLATION,
                        "Installed hydraulic liftgate",
                        EFFECTIVE_AT,
                        RECORDED_AT,
                        Instant.parse("2026-11-16T12:00:00Z")
                );

        modificationRepository.insert(
                organizationId,
                original
        );

        EquipmentModification retrieved =
                modificationRepository.findById(
                        organizationId,
                        original.id()
                ).orElseThrow();

        assertEquals(original, retrieved);
    }

    @Test
    void returnsEmptyWhenModificationDoesNotExist() {

        assertTrue(
                modificationRepository.findById(
                        organizationId,
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void insertsEquipmentModificationLifecycleEvent() {

        EquipmentModification modification =
                insertModification();

        EquipmentModificationEvent event =
                recordedEvent(modification.id());

        insertEvent(event);

        var stored = jdbcTemplate.queryForMap("""
                SELECT
                    modification_id,
                    type,
                    effective_at,
                    recorded_at
                FROM equipment_modification_events
                WHERE id = ?
                """,
                event.id()
        );

        assertEquals(
                modification.id(),
                stored.get("modification_id")
        );

        assertEquals("RECORDED", stored.get("type"));

        assertEquals(
                EFFECTIVE_AT,
                ((Timestamp) stored.get("effective_at")).toInstant()
        );

        assertEquals(
                RECORDED_AT,
                ((Timestamp) stored.get("recorded_at")).toInstant()
        );
    }

    @Test
    void retrievesModificationLifecycleEvents() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent recorded =
                recordedEvent(modificationId);

        EquipmentModificationEvent removed =
                removedEvent(modificationId);

        // Insert out of chronological order.
        insertEvent(removed);
        insertEvent(recorded);

        assertEquals(
                List.of(recorded, removed),
                findEvents(modificationId)
        );
    }

    @Test
    void returnsEmptyListWhenNoModificationEventsExist() {

        assertTrue(
                findEvents(UUID.randomUUID()).isEmpty()
        );
    }

    @Test
    void reconstructsHistoricalModificationLifecycle() {

        UUID modificationId =
                insertModification().id();

        insertEvent(recordedEvent(modificationId));
        insertEvent(removedEvent(modificationId));

        List<EquipmentModificationEvent> events =
                findEvents(modificationId);

        EquipmentModificationLifecycle actualLifecycle =
                EquipmentModificationLifecycle.reconstruct(
                        modificationId,
                        events
                );

        Instant november16 =
                Instant.parse("2026-11-16T12:00:00Z");

        assertFalse(
                actualLifecycle.isEffectiveAt(november16)
        );

        EquipmentModificationLifecycle knownLifecycle =
                EquipmentModificationLifecycle.reconstructAsKnownAt(
                        modificationId,
                        events,
                        november16
                );

        assertTrue(
                knownLifecycle.isEffectiveAt(november16)
        );

        EquipmentModificationLifecycle updatedKnowledge =
                EquipmentModificationLifecycle.reconstructAsKnownAt(
                        modificationId,
                        events,
                        Instant.parse("2026-11-19T12:00:00Z")
                );

        assertFalse(
                updatedKnowledge.isEffectiveAt(november16)
        );
    }

    @Test
    void preventsModificationEventUpdatesAndDeletes() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent event =
                recordedEvent(modificationId);

        insertEvent(event);

        jdbcTemplate.execute("SAVEPOINT before_event_update");

        try {
            assertThrows(
                    DataAccessException.class,
                    () -> jdbcTemplate.update("""
                            UPDATE equipment_modification_events
                            SET recorded_at = ?
                            WHERE id = ?
                            """,
                            Timestamp.from(
                                    Instant.parse("2026-11-15T10:00:00Z")
                            ),
                            event.id()
                    )
            );
        } finally {
            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_event_update"
            );
        }

        jdbcTemplate.execute("SAVEPOINT before_event_delete");

        try {
            assertThrows(
                    DataAccessException.class,
                    () -> jdbcTemplate.update("""
                            DELETE FROM equipment_modification_events
                            WHERE id = ?
                            """,
                            event.id()
                    )
            );
        } finally {
            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_event_delete"
            );
        }

        assertEquals(
                1,
                jdbcTemplate.queryForObject("""
                        SELECT COUNT(*)
                        FROM equipment_modification_events
                        WHERE id = ?
                        """,
                        Integer.class,
                        event.id()
                )
        );
    }

    @Test
    void rejectsDuplicateModificationEventTypes() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent originalEvent =
                recordedEvent(modificationId);

        insertEvent(originalEvent);

        jdbcTemplate.execute("SAVEPOINT before_duplicate_event");

        try {

            EquipmentModificationEvent duplicateEvent =
                    new EquipmentModificationEvent(
                            UUID.randomUUID(),
                            modificationId,
                            EquipmentModificationEventType.RECORDED,
                            EFFECTIVE_AT,
                            RECORDED_AT.plusSeconds(60)
                    );

            assertThrows(
                    DataAccessException.class,
                    () -> insertEvent(duplicateEvent)
            );

        } finally {

            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_duplicate_event"
            );
        }

        List<EquipmentModificationEvent> events =
                findEvents(modificationId);

        assertEquals(1, events.size());
        assertEquals(originalEvent, events.getFirst());
    }

    @Test
    void rejectsRemovalBeforeModificationEffectiveDate() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent invalidRemoval =
                new EquipmentModificationEvent(
                        UUID.randomUUID(),
                        modificationId,
                        EquipmentModificationEventType.REMOVED,
                        Instant.parse("2026-11-09T10:00:00Z"),
                        REMOVAL_RECORDED_AT
                );

        jdbcTemplate.execute("SAVEPOINT before_invalid_removal");

        try {

            assertThrows(
                    DataAccessException.class,
                    () -> insertEvent(invalidRemoval)
            );

        } finally {

            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_invalid_removal"
            );
        }

        assertTrue(findEvents(modificationId).isEmpty());
    }

    @Test
    void validatesDeferredModificationEventSequence() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent removal =
                removedEvent(modificationId);

        EquipmentModificationEvent recording =
                recordedEvent(modificationId);

        jdbcTemplate.execute("SAVEPOINT before_invalid_sequence");

        try {

            insertEvent(removal);

            assertThrows(
                    DataAccessException.class,
                    () -> jdbcTemplate.execute(
                            "SET CONSTRAINTS ALL IMMEDIATE"
                    )
            );

        } finally {

            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_invalid_sequence"
            );
        }

        assertTrue(findEvents(modificationId).isEmpty());

        insertEvent(removal);
        insertEvent(recording);

        jdbcTemplate.execute("SET CONSTRAINTS ALL IMMEDIATE");

        List<EquipmentModificationEvent> events =
                findEvents(modificationId);

        assertEquals(2, events.size());
        assertTrue(events.contains(recording));
        assertTrue(events.contains(removal));
    }

    @Test
    void rejectsRecordedEventWithMismatchedTimestamps() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent invalidEvent =
                new EquipmentModificationEvent(
                        UUID.randomUUID(),
                        modificationId,
                        EquipmentModificationEventType.RECORDED,
                        EFFECTIVE_AT.plusSeconds(3600),
                        RECORDED_AT
                );

        jdbcTemplate.execute("SAVEPOINT before_invalid_recording");

        try {

            assertThrows(
                    DataAccessException.class,
                    () -> insertEvent(invalidEvent)
            );

        } finally {

            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_invalid_recording"
            );
        }

        assertTrue(findEvents(modificationId).isEmpty());
    }

    @Test
    void allowsRemovalEventWithIndependentTimestamps() {

        UUID modificationId =
                insertModification().id();

        EquipmentModificationEvent recorded =
                recordedEvent(modificationId);

        EquipmentModificationEvent removal =
                removedEvent(modificationId);

        insertEvent(recorded);
        insertEvent(removal);

        List<EquipmentModificationEvent> events =
                findEvents(modificationId);

        assertEquals(2, events.size());
        assertTrue(events.contains(recorded));
        assertTrue(events.contains(removal));
    }

    @Test
    void preventsModificationOriginalTimestampChanges() {

        UUID modificationId =
                insertModification().id();

        jdbcTemplate.execute("SAVEPOINT before_timestamp_update");

        try {

            assertThrows(
                    DataAccessException.class,
                    () -> jdbcTemplate.update("""
                            UPDATE equipment_modifications
                            SET effective_at = ?
                            WHERE id = ?
                            """,
                            Timestamp.from(
                                    EFFECTIVE_AT.plusSeconds(3600)
                            ),
                            modificationId
                    )
            );

        } finally {

            jdbcTemplate.execute(
                    "ROLLBACK TO SAVEPOINT before_timestamp_update"
            );
        }

        EquipmentModification retrieved =
                modificationRepository.findById(
                        organizationId,
                        modificationId
                ).orElseThrow();

        assertEquals(EFFECTIVE_AT, retrieved.effectiveAt());
        assertEquals(RECORDED_AT, retrieved.recordedAt());
    }

    @Test
    void preventsCrossOrganizationModificationAccess() {

        EquipmentModification modification =
                insertModification();

        insertEvent(recordedEvent(modification.id()));

        UUID otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        assertTrue(
                modificationRepository.findById(
                        otherOrganizationId,
                        modification.id()
                ).isEmpty()
        );

        assertTrue(
                modificationRepository.findByEquipmentId(
                        otherOrganizationId,
                        modification.equipmentId()
                ).isEmpty()
        );

        assertTrue(
                modificationRepository.findEventsByModificationId(
                        otherOrganizationId,
                        modification.id()
                ).isEmpty()
        );

        assertFalse(
                modificationRepository.markRemoved(
                        otherOrganizationId,
                        modification.id(),
                        REMOVED_AT
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> modificationRepository.insertEvent(
                        otherOrganizationId,
                        removedEvent(modification.id())
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> modificationRepository.insert(
                        otherOrganizationId,
                        new EquipmentModification(
                                UUID.randomUUID(),
                                modification.equipmentId(),
                                null,
                                EquipmentModificationType.INSTALLATION,
                                "Unauthorized modification",
                                EFFECTIVE_AT,
                                RECORDED_AT
                        )
                )
        );

        assertNull(
                modificationRepository.findById(
                        organizationId,
                        modification.id()
                ).orElseThrow().removedAt()
        );

        assertEquals(1, findEvents(modification.id()).size());
    }
}