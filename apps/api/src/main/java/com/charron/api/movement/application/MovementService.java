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

    // ========================================================
    // Movement creation
    // ========================================================

    @Transactional
    public Movement create(
            String reference,
            String origin,
            String destination,
            Instant plannedDeparture,
            Instant plannedArrival
    ) {

        Movement movement = Movement.plan(
                reference,
                origin,
                destination,
                plannedDeparture,
                plannedArrival
        );

        if (repository.existsByReference(
                movement.reference()
        )) {

            throw new DuplicateMovementReferenceException(
                    movement.reference()
            );
        }

        repository.save(movement);

        return movement;
    }

    // ========================================================
    // Execute explicitly authorized dispatch
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Movement dispatch(
            UUID movementId,
            UUID expectedAuthorizationId,
            long expectedOperationalRevision
    ) {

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

        // Serialize dispatch execution against concurrent
        // lifecycle transitions and operational modifications.

        Movement current = lockMovement(movementId);

        // Validate the domain transition before applying
        // dispatch-specific operational requirements.

        Movement updated =
                current.transitionTo(
                        MovementStatus.DISPATCHED
                );

        // Validate the exact authorization reviewed by
        // the operator.
        //
        // This service participates in the existing
        // transaction. The movement lock remains held
        // through validation and status persistence.

        authorizationService.requireCurrentAuthorization(
                movementId,
                expectedAuthorizationId,
                expectedOperationalRevision
        );

        // Persist only after the bound authorization,
        // manifest, operational revision and readiness
        // requirements have been satisfied.

        return persistTransition(
                current,
                updated
        );
    }

    // ========================================================
    // Non-dispatch lifecycle transitions
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Movement transition(
            UUID movementId,
            MovementStatus targetStatus
    ) {

        Objects.requireNonNull(
                movementId,
                "Movement ID is required"
        );

        Objects.requireNonNull(
                targetStatus,
                "Target status is required"
        );

        // Dispatch must use the dedicated execution method.
        //
        // The generic lifecycle transition method must never
        // provide an alternative dispatch execution path.

        if (targetStatus == MovementStatus.DISPATCHED) {

            throw new DispatchAuthorizationConflictException(
                    movementId,
                    "DISPATCH_EXECUTION_CONTEXT_REQUIRED",
                    "Dispatch execution requires an explicit "
                            + "authorization ID and operational revision"
            );
        }

        Movement current = lockMovement(movementId);

        Movement updated =
                current.transitionTo(targetStatus);

        return persistTransition(
                current,
                updated
        );
    }

    // ========================================================
    // Movement locking
    // ========================================================

    private Movement lockMovement(UUID movementId) {

        return repository.findByIdForUpdate(movementId)
                .orElseThrow(
                        () -> new MovementNotFoundException(
                                movementId
                        )
                );
    }

    // ========================================================
    // Persist validated lifecycle transition
    // ========================================================

    private Movement persistTransition(
            Movement current,
            Movement updated
    ) {

        boolean persisted = repository.updateStatus(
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

    // ========================================================
    // Movement retrieval
    // ========================================================

    @Transactional(readOnly = true)
    public Optional<Movement> findById(UUID id) {

        return repository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<Movement> findAll() {

        return repository.findAll();
    }
}