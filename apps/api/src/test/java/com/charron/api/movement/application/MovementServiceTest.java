package com.charron.api.movement.application;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MovementServiceTest {

    private final UUID organizationId = UUID.randomUUID();

    private MovementRepository repository;

    private MovementDispatchAuthorizationService
            authorizationService;

    private MovementService service;

    private static final Instant DEPARTURE =
            Instant.parse("2026-12-01T08:00:00Z");

    private static final Instant ARRIVAL =
            Instant.parse("2026-12-02T08:00:00Z");

    @BeforeEach
    void setUp() {

        repository =
                mock(MovementRepository.class);

        authorizationService =
                mock(MovementDispatchAuthorizationService.class);

        service = new MovementService(
                repository,
                authorizationService
        );
    }

    @AfterEach
    void verifyAuthorizationWasNotInvoked() {

        verifyNoInteractions(authorizationService);
    }

    private Movement createMovement() {

        return Movement.plan(
                "MOV-001",
                "Denver, CO",
                "Dallas, TX",
                DEPARTURE,
                ARRIVAL
        );
    }

    @Test
    void createsAndPersistsPlannedMovement() {

        when(repository.existsByReference(organizationId, "MOV-001"))
                .thenReturn(false);

        Movement movement = service.create(
                organizationId,
                "MOV-001",
                "Denver, CO",
                "Dallas, TX",
                DEPARTURE,
                ARRIVAL
        );

        assertEquals(
                "MOV-001",
                movement.reference()
        );

        assertEquals(
                MovementStatus.PLANNED,
                movement.status()
        );

        verify(repository).save(organizationId, movement);
    }

    @Test
    void rejectsDuplicateReference() {

        when(repository.existsByReference(organizationId, "MOV-001"))
                .thenReturn(true);

        assertThrows(
                DuplicateMovementReferenceException.class,
                () -> service.create(
                        organizationId,
                        "MOV-001",
                        "Denver, CO",
                        "Dallas, TX",
                        DEPARTURE,
                        ARRIVAL
                )
        );

        verify(repository, never()).save(eq(organizationId), any());
    }

    @Test
    void retrievesMovementById() {

        Movement movement = createMovement();

        when(repository.findById(organizationId, movement.id()))
                .thenReturn(Optional.of(movement));

        assertEquals(
                movement,
                service.findById(organizationId, movement.id()).orElseThrow()
        );
    }

    @Test
    void listsMovements() {

        Movement movement = createMovement();

        when(repository.findAll(organizationId))
                .thenReturn(List.of(movement));

        assertEquals(
                List.of(movement),
                service.findAll(organizationId)
        );
    }

    @Test
    void normalizesReferenceBeforeCheckingDuplicates() {

        when(repository.existsByReference(organizationId, "MOV-001"))
                .thenReturn(true);

        assertThrows(
                DuplicateMovementReferenceException.class,
                () -> service.create(
                        organizationId,
                        " MOV-001 ",
                        "Denver, CO",
                        "Dallas, TX",
                        DEPARTURE,
                        ARRIVAL
                )
        );

        verify(repository)
                .existsByReference(organizationId, "MOV-001");

        verify(repository, never()).save(eq(organizationId), any());
    }
}
