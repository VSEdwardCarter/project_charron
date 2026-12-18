package com.charron.api.planning.domain;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.GeographicDistance;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceOperationalContext.TransferContext;

import com.charron.api.travel.domain.GeographicTravelTimeRangeModel;
import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import com.charron.api.travel.domain
        .TravelDurationEstimate.Source;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public final class ShipmentSequenceTransferResolver {

    private ShipmentSequenceTransferResolver() {
    }

    public record TransferKey(

            Action departure,

            Action arrival

    ) {

        public TransferKey {

            Objects.requireNonNull(departure);
            Objects.requireNonNull(arrival);

            if (departure == arrival) {

                throw new IllegalArgumentException(
                        "Transfer requires distinct actions"
                );
            }
        }

        public static TransferKey from(
                TransferContext transfer
        ) {

            Objects.requireNonNull(transfer);

            return new TransferKey(

                    transfer.departure().action(),

                    transfer.arrival().action()
            );
        }
    }

    // ========================================================
    // Transfer estimation
    // ========================================================

    public static List<Optional<TravelDurationRangeEstimate>>
    resolve(

            ShipmentSequenceOperationalContext context,

            Map<TransferKey, List<TravelDurationRangeEstimate>>
                    availableEstimates,

            Optional<GeographicTravelTimeRangeModel>
                    geographicModel

    ) {

        Objects.requireNonNull(context);
        Objects.requireNonNull(geographicModel);

        var supplied = Map.copyOf(
                Objects.requireNonNull(availableEstimates)
        );

        Set<TransferKey> validTransfers =
                context.transfers()
                        .stream()
                        .map(TransferKey::from)
                        .collect(Collectors.toUnmodifiableSet());

        if (!validTransfers.containsAll(
                supplied.keySet()
        )) {

            throw new IllegalArgumentException(
                    "Supplied estimate does not belong "
                            + "to the transportation sequence"
            );
        }

        List<Optional<TravelDurationRangeEstimate>>
                resolved = new ArrayList<>();

        for (var transfer : context.transfers()) {

            var key = TransferKey.from(transfer);

            var estimates = List.copyOf(

                    supplied.getOrDefault(
                            key,
                            List.of()
                    )
            );

            resolved.add(

                    preferredEstimate(estimates)

                            .or(() ->
                                    approximate(
                                            transfer,
                                            geographicModel
                                    )
                            )
            );
        }

        return List.copyOf(resolved);
    }

    // ========================================================
    // Supplied estimate priority
    // ========================================================

    private static Optional<TravelDurationRangeEstimate>
    preferredEstimate(

            List<TravelDurationRangeEstimate> estimates

    ) {

        Map<Source, TravelDurationRangeEstimate> bySource =
                new EnumMap<>(Source.class);

        for (var estimate : estimates) {

            if (estimate.source()
                    == Source.GEOGRAPHIC_APPROXIMATION) {

                throw new IllegalArgumentException(
                        "Geographic estimates must be generated "
                                + "from the supplied model"
                );
            }

            if (bySource.put(
                    estimate.source(),
                    estimate
            ) != null) {

                throw new IllegalArgumentException(
                        "Multiple competing estimates from "
                                + "the same source"
                );
            }
        }

        return Optional.ofNullable(
                        bySource.get(
                                Source.OPERATOR_PROVIDED
                        )
                )

                .or(() -> Optional.ofNullable(
                        bySource.get(
                                Source.ROUTING_ESTIMATE
                        )
                ))

                .or(() -> Optional.ofNullable(
                        bySource.get(
                                Source.HISTORICAL_ESTIMATE
                        )
                ));
    }

    // ========================================================
    // Geographic approximation
    // ========================================================

    private static Optional<TravelDurationRangeEstimate>
    approximate(

            TransferContext transfer,

            Optional<GeographicTravelTimeRangeModel>
                    geographicModel

    ) {

        if (geographicModel.isEmpty()) {

            return Optional.empty();
        }

        // A shared facility does not establish whether
        // additional internal transportation is necessary.

        if (transfer.isSameOperationalLocation()) {

            return Optional.empty();
        }

        GeographicCoordinates departure =
                transfer.departure()
                        .endpoint()
                        .coordinates();

        GeographicCoordinates arrival =
                transfer.arrival()
                        .endpoint()
                        .coordinates();

        if (sameGeographicPosition(
                departure,
                arrival
        )) {

            return Optional.empty();
        }

        double distance = GeographicDistance.betweenMeters(

                departure,

                arrival
        );

        // Distinct operational locations cannot be assigned
        // zero travel solely from geographic separation.

        if (distance <= 0.0) {

            return Optional.empty();
        }

        return geographicModel.map(
                model -> model.estimate(distance)
        );
    }

    private static boolean sameGeographicPosition(

            GeographicCoordinates first,

            GeographicCoordinates second

    ) {

        if (first.latitude() != second.latitude()) {

            return false;
        }

        if (Math.abs(first.latitude()) == 90.0) {

            return true;
        }

        return first.longitude() == second.longitude()

                || Math.abs(

                first.longitude()
                        - second.longitude()

        ) == 360.0;
    }
}