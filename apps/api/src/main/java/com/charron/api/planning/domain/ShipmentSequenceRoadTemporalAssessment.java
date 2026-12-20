package com.charron.api.planning.domain;

import com.charron.api.routing.domain.RoadRoutingOutcome;

import com.charron.api.travel.domain.TravelDurationEstimate;
import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import com.charron.api.travel.domain
        .TravelDurationEstimate.Source;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.Attempted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.TransferAssessment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class ShipmentSequenceRoadTemporalAssessment {

    public static final String BASIS_REFERENCE =
            "charron:road-based-temporal-assessment:v1";

    private final ShipmentSequenceTemporalPlanner.Assessment
            originalAssessment;

    private final ShipmentSequenceRoadRoutingAssessment
            routingAssessment;

    private final TemporalPlanningRangeAssessment
            refinedAssessment;

    private ShipmentSequenceRoadTemporalAssessment(

            ShipmentSequenceTemporalPlanner.Assessment
                    originalAssessment,

            ShipmentSequenceRoadRoutingAssessment
                    routingAssessment,

            TemporalPlanningRangeAssessment
                    refinedAssessment

    ) {

        this.originalAssessment = originalAssessment;

        this.routingAssessment = routingAssessment;

        this.refinedAssessment = refinedAssessment;
    }

    // ========================================================
    // Road-based temporal refinement
    //
    // Preserve the original handling evidence, operational
    // service windows, and initial arrival assumption.
    //
    // Replace only the transfer duration estimates.
    //
    // Routing failures remain explicit and do not trigger
    // geographic approximation within this assessment.
    // ========================================================

    public static ShipmentSequenceRoadTemporalAssessment evaluate(

            ShipmentSequenceTemporalPlanner.Assessment
                    originalAssessment,

            ShipmentSequenceRoadRoutingAssessment
                    routingAssessment

    ) {

        Objects.requireNonNull(originalAssessment);

        Objects.requireNonNull(routingAssessment);

        if (!originalAssessment.sequence().equals(
                routingAssessment.sequence()
        )) {

            throw new IllegalArgumentException(
                    "Temporal and road routing assessments "
                            + "must describe the same sequence"
            );
        }

        var originalRequest = originalAssessment

                .temporalAssessment()

                .request();

        List<Optional<TravelDurationRangeEstimate>>
                refinedTransfers = new ArrayList<>();

        for (int index = 0;

             index < routingAssessment.transfers().size();

             index++) {

            var previousEstimate = originalRequest

                    .transferEstimates()

                    .get(index);

            var routingTransfer = routingAssessment

                    .transfers()

                    .get(index);

            refinedTransfers.add(

                    resolveTransfer(

                            previousEstimate,

                            routingTransfer
                    )
            );
        }

        var refinedRequest = new TemporalPlanningRangeRequest(

                originalRequest.initialArrivalAt(),

                originalRequest.stops(),

                refinedTransfers
        );

        var refinedAssessment =
                TemporalPlanningRangeAssessment.evaluate(

                        refinedRequest
                );

        return new ShipmentSequenceRoadTemporalAssessment(

                originalAssessment,

                routingAssessment,

                refinedAssessment
        );
    }

    // ========================================================
    // Transfer duration evidence
    // ========================================================

    private static Optional<TravelDurationRangeEstimate>
    resolveTransfer(

            Optional<TravelDurationRangeEstimate>
                    previousEstimate,

            TransferAssessment routingTransfer

    ) {

        // Preserve explicit operator-provided durations.

        if (previousEstimate.isPresent()

                && previousEstimate.orElseThrow().source()
                == Source.OPERATOR_PROVIDED) {

            return previousEstimate;
        }

        // Use calculated road routing durations only when
        // a routing request completed successfully.

        if (routingTransfer instanceof Attempted attempted

                && attempted.outcome()
                instanceof RoadRoutingOutcome.Success success) {

            var estimate = new TravelDurationEstimate(

                    success.travelDuration(),

                    Source.ROUTING_ESTIMATE
            );

            var provenance = success.provenance();

            String basisReference =

                    "charron:road-routing:v1:"

                            + provenance.provider()

                            + ":"

                            + provenance.calculatedAt();

            return Optional.of(

                    TravelDurationRangeEstimate.fromExactEstimate(

                            estimate,

                            basisReference
                    )
            );
        }

        // A failed or unperformed routing operation does
        // not establish a road-based travel duration.
        //
        // The original assessment continues to retain any
        // geographic approximation or historical estimate.

        return Optional.empty();
    }

    // ========================================================
    // Assessment access
    // ========================================================

    public ShipmentPlanningSequence sequence() {

        return originalAssessment.sequence();
    }

    public ShipmentSequenceTemporalPlanner.Assessment
    originalAssessment() {

        return originalAssessment;
    }

    public ShipmentSequenceRoadRoutingAssessment
    routingAssessment() {

        return routingAssessment;
    }

    public TemporalPlanningRangeAssessment
    refinedAssessment() {

        return refinedAssessment;
    }

    public String basisReference() {

        return BASIS_REFERENCE;
    }
}