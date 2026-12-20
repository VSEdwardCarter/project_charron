package com.charron.api.planning.domain;

import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.TruckRoutingProfile;

import com.charron.api.planning.domain
        .ShipmentSequenceOperationalContext.TransferContext;

import com.charron.api.planning.domain
        .ShipmentSequenceTransferResolver.TransferKey;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public record ShipmentSequenceRoadRoutingAssessment(

        ShipmentPlanningSequence sequence,

        List<TransferAssessment> transfers

) {

    // ========================================================
    // Transfers for which no routing request was made
    // ========================================================

    public enum NotRoutedReason {

        SAME_OPERATIONAL_LOCATION,

        COINCIDENT_COORDINATES,

        PAYLOAD_EXCEEDS_CAPACITY,

        INCOMPLETE_VEHICLE_PROFILE,

        GROSS_WEIGHT_OUT_OF_RANGE
    }

    // ========================================================
    // Transfer-specific routing evidence
    // ========================================================

    public sealed interface TransferAssessment

            permits Attempted, NotRouted {

        TransferContext transfer();

        default TransferKey key() {

            return TransferKey.from(transfer());
        }
    }

    public record Attempted(

            TransferContext transfer,

            RoadRoutingOutcome outcome

    ) implements TransferAssessment {

        public Attempted {

            Objects.requireNonNull(transfer);
            Objects.requireNonNull(outcome);

            var expectedWaypoints = List.of(

                    transfer.departure()
                            .endpoint()
                            .coordinates(),

                    transfer.arrival()
                            .endpoint()
                            .coordinates()
            );

            if (!expectedWaypoints.equals(
                    outcome.request().waypoints()
            )) {

                throw new IllegalArgumentException(
                        "Routing outcome does not match "
                                + "the operational transfer"
                );
            }
        }
    }

    public record NotRouted(

            TransferContext transfer,

            NotRoutedReason reason,

            Optional<TruckRoutingProfile> resolvedProfile

    ) implements TransferAssessment {

        public NotRouted {

            Objects.requireNonNull(transfer);
            Objects.requireNonNull(reason);
            Objects.requireNonNull(resolvedProfile);

            if (reason ==
                    NotRoutedReason.INCOMPLETE_VEHICLE_PROFILE) {

                if (resolvedProfile.isEmpty()

                        || resolvedProfile.orElseThrow()
                        .hasCompleteCharacteristics()) {

                    throw new IllegalArgumentException(
                            "Incomplete vehicle profile evidence "
                                    + "is required"
                    );
                }
            }
        }
    }

    // ========================================================
    // Sequence validation
    // ========================================================

    public ShipmentSequenceRoadRoutingAssessment {

        Objects.requireNonNull(sequence);

        transfers = List.copyOf(
                Objects.requireNonNull(transfers)
        );

        var expectedTransfers =
                ShipmentSequenceOperationalContext

                        .derive(sequence)

                        .transfers();

        var assessedTransfers = transfers.stream()

                .map(TransferAssessment::transfer)

                .toList();

        if (!expectedTransfers.equals(assessedTransfers)) {

            throw new IllegalArgumentException(
                    "Routing assessments must match every "
                            + "operational transfer in sequence order"
            );
        }
    }

    // ========================================================
    // Assessment access
    // ========================================================

    public List<Attempted> attemptedTransfers() {

        return transfers.stream()

                .filter(Attempted.class::isInstance)

                .map(Attempted.class::cast)

                .toList();
    }

    public List<Attempted> successfulTransfers() {

        return attemptedTransfers().stream()

                .filter(transfer ->
                        transfer.outcome()
                                instanceof RoadRoutingOutcome.Success
                )

                .toList();
    }

    public List<Attempted> failedTransfers() {

        return attemptedTransfers().stream()

                .filter(transfer ->
                        transfer.outcome()
                                instanceof RoadRoutingOutcome.Failure
                )

                .toList();
    }

    public List<NotRouted> notRoutedTransfers() {

        return transfers.stream()

                .filter(NotRouted.class::isInstance)

                .map(NotRouted.class::cast)

                .toList();
    }

    public TransferAssessment transfer(
            TransferKey key
    ) {

        Objects.requireNonNull(key);

        return transfers.stream()

                .filter(transfer ->
                        transfer.key().equals(key)
                )

                .findFirst()

                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Transfer is not part of sequence"
                        )
                );
    }
}