package com.charron.api.movement.application;

import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class MovementService {

    private final MovementRepository repository;

    private final MovementDispatchAuthorizationService
            authorizationService;

    public MovementService(
            MovementRepository repository,
            MovementDispatchAuthorizationService authorizationService
    ) {

        this.repository =
                Objects.requireNonNull(repository);

        this.authorizationService =
                Objects.requireNonNull(authorizationService);
    }

    @Transactional
    public Movement create(
            UUID organizationId,
            String reference,
            String origin,
            String destination,
            Instant plannedDeparture,
            Instant plannedArrival
    ) {

        Objects.requireNonNull(organizationId);

        Movement movement = Movement.plan(
                reference,
                origin,
                destination,
                plannedDeparture,
                plannedArrival
        );

        if (repository.existsByReference(
                organizationId,
                movement.reference()
        )) {

            throw new DuplicateMovementReferenceException(
                    movement.reference()
            );
        }

        repository.save(
                organizationId,
                movement
        );

        return movement;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Movement dispatch(
            UUID organizationId,
            UUID movementId,
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                expectedAuthorizationId,
                "Expected authorization ID is required"
        );

        if (expectedOperationalRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected operational revision cannot be negative"
            );
        }

        Movement current = lockMovement(
                organizationId,
                movementId
        );

        Movement updated =
                current.transitionTo(
                        MovementStatus.DISPATCHED
                );

        authorizationService.requireCurrentAuthorization(
                organizationId,
                movementId,
                expectedAuthorizationId,
                expectedOperationalRevision
        );

        return persistTransition(
                organizationId,
                current,
                updated
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Movement transition(
            UUID organizationId,
            UUID movementId,
            MovementStatus targetStatus
    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                targetStatus,
                "Target status is required"
        );

        // Dispatch must use the dedicated execution method.
        if (targetStatus == MovementStatus.DISPATCHED) {

            throw new DispatchAuthorizationConflictException(
                    movementId,
                    "DISPATCH_EXECUTION_CONTEXT_REQUIRED",
                    "Dispatch execution requires an explicit "
                            + "authorization ID and operational revision"
            );
        }

        Movement current = lockMovement(
                organizationId,
                movementId
        );

        Movement updated =
                current.transitionTo(targetStatus);

        return persistTransition(
                organizationId,
                current,
                updated
        );
    }

    private Movement lockMovement(
            UUID organizationId,
            UUID movementId
    ) {

        return repository.findByIdForUpdate(
                        organizationId,
                        movementId
                )
                .orElseThrow(
                        () -> new MovementNotFoundException(
                                movementId
                        )
                );
    }

    private Movement persistTransition(
            UUID organizationId,
            Movement current,
            Movement updated
    ) {

        boolean persisted = repository.updateStatus(
                organizationId,
                current.id(),
                current.status(),
                updated.status(),
                updated.updatedAt()
        );

        if (!persisted) {

            throw new MovementTransitionConflictException(
                    current.id(),
                    current.status(),
                    updated.status()
            );
        }

        return updated;
    }

    @Transactional(readOnly = true)
    public Optional<Movement> findById(
            UUID organizationId,
            UUID id
    ) {

        Objects.requireNonNull(organizationId);

        return repository.findById(
                organizationId,
                id
        );
    }

    @Transactional(readOnly = true)
    public List<Movement> findAll(
            UUID organizationId
    ) {

        Objects.requireNonNull(organizationId);

        return repository.findAll(organizationId);
    }
}