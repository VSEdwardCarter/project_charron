package com.charron.api.planning.application;

import com.charron.api.loading.domain.LoadWeightFeasibility;
import com.charron.api.location.domain.GeographicCoordinates;

import com.charron.api.planning.domain
        .ShipmentSequenceOperationalContext.TransferContext;

import com.charron.api.planning.domain
        .ShipmentSequencePayloadAssessment;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.Attempted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRouted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRoutedReason;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.TransferAssessment;

import com.charron.api.planning.domain
        .ShipmentSequenceRoutingProfileResolver;

import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.TruckRoutingProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class ShipmentSequenceRoadRoutingService {

    private final RoadRoutingProvider routingProvider;

    public ShipmentSequenceRoadRoutingService(
            RoadRoutingProvider routingProvider
    ) {

        this.routingProvider = Objects.requireNonNull(
                routingProvider
        );
    }

    // ========================================================
    // Assess one selected transportation sequence.
    //
    // Requests are intentionally executed sequentially.
    //
    // No database transaction or persistence operation is
    // established by this service.
    // ========================================================

    public ShipmentSequenceRoadRoutingAssessment assess(

            ShipmentSequencePayloadAssessment payloadAssessment,

            TruckRoutingProfile baselineProfile

    ) {

        Objects.requireNonNull(payloadAssessment);
        Objects.requireNonNull(baselineProfile);

        var operationalContext = payloadAssessment

                .cargoContext()

                .operationalContext();

        List<TransferAssessment> results =
                new ArrayList<>();

        for (var transfer : operationalContext.transfers()) {

            results.add(

                    assessTransfer(

                            transfer,

                            payloadAssessment,

                            baselineProfile
                    )
            );
        }

        return new ShipmentSequenceRoadRoutingAssessment(

                payloadAssessment.sequence(),

                results
        );
    }

    // ========================================================
    // Transfer-specific routing
    // ========================================================

    private TransferAssessment assessTransfer(

            TransferContext transfer,

            ShipmentSequencePayloadAssessment payloadAssessment,

            TruckRoutingProfile baselineProfile

    ) {

        if (transfer.isSameOperationalLocation()) {

            return notRouted(

                    transfer,

                    NotRoutedReason.SAME_OPERATIONAL_LOCATION
            );
        }

        var departure = transfer.departure()
                .endpoint()
                .coordinates();

        var arrival = transfer.arrival()
                .endpoint()
                .coordinates();

        if (sameGeographicPosition(departure, arrival)) {

            return notRouted(

                    transfer,

                    NotRoutedReason.COINCIDENT_COORDINATES
            );
        }

        var departurePayload = payloadAssessment

                .stop(transfer.departure().action())

                .after();

        if (departurePayload.status() ==
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY) {

            return notRouted(

                    transfer,

                    NotRoutedReason.PAYLOAD_EXCEEDS_CAPACITY
            );
        }

        TruckRoutingProfile profile;

        try {

            profile = ShipmentSequenceRoutingProfileResolver

                    .resolveFromPayload(

                            baselineProfile,

                            departurePayload
                    );

        } catch (ArithmeticException exception) {

            return notRouted(

                    transfer,

                    NotRoutedReason.GROSS_WEIGHT_OUT_OF_RANGE
            );
        }

        if (!profile.hasCompleteCharacteristics()) {

            return new NotRouted(

                    transfer,

                    NotRoutedReason.INCOMPLETE_VEHICLE_PROFILE,

                    Optional.of(profile)
            );
        }

        // Departure time remains unspecified because the
        // currently supported routing model is static.

        var request = new RoadRoutingRequest(

                List.of(departure, arrival),

                profile,

                Optional.empty()
        );

        var outcome = Objects.requireNonNull(

                routingProvider.route(request),

                "Routing provider returned no outcome"
        );

        if (!request.equals(outcome.request())) {

            throw new IllegalStateException(
                    "Routing provider returned an outcome "
                            + "for a different request"
            );
        }

        return new Attempted(

                transfer,

                outcome
        );
    }

    // ========================================================
    // Transfer applicability
    // ========================================================

    private static NotRouted notRouted(

            TransferContext transfer,

            NotRoutedReason reason

    ) {

        return new NotRouted(

                transfer,

                reason,

                Optional.empty()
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

                first.longitude() - second.longitude()

        ) == 360.0;
    }
}