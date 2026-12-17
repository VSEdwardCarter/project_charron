package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentCargo;
import com.charron.api.shipment.domain.ShipmentStatus;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class ShipmentService {

    private final ShipmentRepository repository;

    public ShipmentService(
            ShipmentRepository repository
    ) {

        this.repository = Objects.requireNonNull(
                repository,
                "Shipment repository is required"
        );
    }

    // ========================================================
    // Shipment creation
    // ========================================================

    @Transactional
    public Shipment create(

            UUID organizationId,
            String reference,

            UUID originLocationId,
            UUID destinationLocationId,

            Instant availableForPickupAt,
            Instant deliveryWindowStart,
            Instant deliveryWindowEnd,

            List<RequestedCargo> requestedCargo

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        List<RequestedCargo> composition =
                List.copyOf(
                        Objects.requireNonNull(
                                requestedCargo,
                                "Requested cargo is required"
                        )
                );

        if (composition.isEmpty()) {

            throw new IllegalArgumentException(
                    "A new shipment must contain "
                            + "at least one cargo type"
            );
        }

        List<ShipmentCargo> cargo = composition
                .stream()
                .map(request -> new ShipmentCargo(
                        UUID.randomUUID(),
                        request.cargoId(),
                        request.quantity()
                ))
                .toList();

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        Shipment shipment = new Shipment(

                UUID.randomUUID(),
                organizationId,
                reference,

                originLocationId,
                destinationLocationId,

                availableForPickupAt,
                deliveryWindowStart,
                deliveryWindowEnd,

                ShipmentStatus.PENDING,

                0L,

                cargo,

                now,
                now
        );

        repository.insert(
                organizationId,
                shipment
        );

        return repository.findById(
                organizationId,
                shipment.id()
        ).orElseThrow(
                () -> new IllegalStateException(
                        "Persisted shipment could not be retrieved"
                )
        );
    }

    // ========================================================
    // Shipment modification
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Shipment modify(

            UUID organizationId,
            UUID shipmentId,
            long expectedDemandRevision,

            String reference,

            UUID originLocationId,
            UUID destinationLocationId,

            Instant availableForPickupAt,
            Instant deliveryWindowStart,
            Instant deliveryWindowEnd,

            List<RequestedCargo> requestedCargo

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        if (expectedDemandRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected demand revision cannot be negative"
            );
        }

        List<RequestedCargo> composition =
                List.copyOf(
                        Objects.requireNonNull(
                                requestedCargo,
                                "Requested cargo is required"
                        )
                );

        if (composition.isEmpty()) {

            throw new IllegalArgumentException(
                    "Shipment must contain at least one cargo type"
            );
        }

        Shipment current = repository.findByIdForUpdate(
                organizationId,
                shipmentId
        ).orElseThrow(
                () -> new NoSuchElementException(
                        "Shipment not found"
                )
        );

        if (current.demandRevision() != expectedDemandRevision) {

            throw new OptimisticLockingFailureException(
                    "Shipment demand revision has changed. "
                            + "Expected: " + expectedDemandRevision
                            + ", current: " + current.demandRevision()
            );
        }

        if (current.status() != ShipmentStatus.PENDING) {

            throw new ShipmentLifecycleConflictException(
                    "Only pending shipments can be modified"
            );
        }

        Map<UUID, ShipmentCargo> existing =
                new HashMap<>();

        for (ShipmentCargo line : current.cargo()) {

            existing.put(
                    line.cargoId(),
                    line
            );
        }

        List<ShipmentCargo> desired = composition
                .stream()
                .map(request -> {

                    ShipmentCargo previous =
                            existing.get(request.cargoId());

                    UUID lineId = previous == null
                            ? UUID.randomUUID()
                            : previous.id();

                    return new ShipmentCargo(
                            lineId,
                            request.cargoId(),
                            request.quantity()
                    );
                })
                .toList();

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        Instant updatedAt = now.isBefore(
                current.updatedAt()
        )
                ? current.updatedAt()
                : now;

        Shipment replacement = new Shipment(

                current.id(),
                current.organizationId(),
                reference,

                originLocationId,
                destinationLocationId,

                availableForPickupAt,
                deliveryWindowStart,
                deliveryWindowEnd,

                current.status(),

                current.demandRevision(),

                desired,

                current.createdAt(),
                updatedAt
        );

        if (sameDemand(current, replacement)) {

            return current;
        }

        boolean modified = repository.update(
                organizationId,
                current,
                replacement
        );

        if (!modified) {

            throw new OptimisticLockingFailureException(
                    "Shipment modification could not be applied "
                            + "to the expected demand revision"
            );
        }

        return repository.findById(
                organizationId,
                shipmentId
        ).orElseThrow(
                () -> new IllegalStateException(
                        "Modified shipment could not be retrieved"
                )
        );
    }

    private static boolean sameDemand(
            Shipment first,
            Shipment second
    ) {

        return first.reference().equals(second.reference())

                && first.originLocationId().equals(
                        second.originLocationId()
                )

                && first.destinationLocationId().equals(
                        second.destinationLocationId()
                )

                && first.availableForPickupAt().equals(
                        second.availableForPickupAt()
                )

                && first.deliveryWindowStart().equals(
                        second.deliveryWindowStart()
                )

                && first.deliveryWindowEnd().equals(
                        second.deliveryWindowEnd()
                )

                && Set.copyOf(first.cargo()).equals(
                        Set.copyOf(second.cargo())
                );
    }

    // ========================================================
    // Shipment cancellation
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Shipment cancel(
            UUID organizationId,
            UUID shipmentId,
            long expectedDemandRevision
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        if (expectedDemandRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected demand revision cannot be negative"
            );
        }

        Shipment current = repository.findByIdForUpdate(
                organizationId,
                shipmentId
        ).orElseThrow(
                () -> new NoSuchElementException(
                        "Shipment not found"
                )
        );

        if (current.demandRevision() != expectedDemandRevision) {

            throw new OptimisticLockingFailureException(
                    "Shipment demand revision has changed. "
                            + "Expected: " + expectedDemandRevision
                            + ", current: " + current.demandRevision()
            );
        }

        if (current.status() != ShipmentStatus.PENDING) {

            throw new ShipmentLifecycleConflictException(
                    "Only pending shipments can be cancelled"
            );
        }

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        boolean cancelled = repository.cancel(
                organizationId,
                shipmentId,
                expectedDemandRevision,
                now
        );

        if (!cancelled) {

            throw new OptimisticLockingFailureException(
                    "Shipment cancellation could not be applied "
                            + "to the expected demand revision"
            );
        }

        return repository.findById(
                organizationId,
                shipmentId
        ).orElseThrow(
                () -> new IllegalStateException(
                        "Cancelled shipment could not be retrieved"
                )
        );
    }

    // ========================================================
    // Shipment retrieval
    // ========================================================

    @Transactional(readOnly = true)
    public Optional<Shipment> findById(
            UUID organizationId,
            UUID shipmentId
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        return repository.findById(
                organizationId,
                shipmentId
        );
    }

    // ========================================================
    // Shipment listing
    // ========================================================

    @Transactional(readOnly = true)
    public List<Shipment> findPage(
            UUID organizationId,
            Optional<ShipmentStatus> status,
            Optional<String> reference,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                status,
                "Shipment status filter is required"
        );

        Objects.requireNonNull(
                reference,
                "Shipment reference filter is required"
        );

        return repository.findPage(
                organizationId,
                status,
                reference,
                limit,
                offset
        );
    }

    // ========================================================
    // Shipment creation input
    // ========================================================

    public record RequestedCargo(

            UUID cargoId,
            int quantity

    ) {

        public RequestedCargo {

            Objects.requireNonNull(
                    cargoId,
                    "Cargo ID is required"
            );

            if (quantity <= 0) {

                throw new IllegalArgumentException(
                        "Requested cargo quantity must be positive"
                );
            }
        }
    }
}