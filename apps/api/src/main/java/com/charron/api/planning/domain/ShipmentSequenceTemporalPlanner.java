package com.charron.api.planning.domain;

import com.charron.api.handling.domain.StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.travel.domain
        .TravelDurationRangeEstimate;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class ShipmentSequenceTemporalPlanner {

    private ShipmentSequenceTemporalPlanner() {
    }

    public record StopHandling(

            StopHandlingRangeEstimate estimate,

            Set<Activity> undeterminedActivities

    ) {

        public StopHandling {

            Objects.requireNonNull(estimate);

            undeterminedActivities = Set.copyOf(
                    Objects.requireNonNull(
                            undeterminedActivities
                    )
            );
        }
    }

    public static final class Assessment {

        private final ShipmentPlanningSequence sequence;

        private final TemporalPlanningRangeAssessment
                temporalAssessment;

        private Assessment(

                ShipmentPlanningSequence sequence,

                TemporalPlanningRangeAssessment temporalAssessment

        ) {

            this.sequence = sequence;

            this.temporalAssessment = temporalAssessment;
        }

        public ShipmentPlanningSequence sequence() {

            return sequence;
        }

        public TemporalPlanningRangeAssessment
        temporalAssessment() {

            return temporalAssessment;
        }
    }

    // ========================================================
    // Transportation sequence planning
    // ========================================================

    public static Assessment evaluate(

            ShipmentPlanningSequence sequence,

            Instant initialArrivalAt,

            Map<ShipmentPlanningSequence.Action, StopHandling>
                    handlingByAction,

            List<Optional<TravelDurationRangeEstimate>>
                    transferEstimates

    ) {

        Objects.requireNonNull(sequence);
        Objects.requireNonNull(initialArrivalAt);

        var handling = Map.copyOf(
                Objects.requireNonNull(handlingByAction)
        );

        if (!handling.keySet().equals(
                EnumSet.allOf(
                        ShipmentPlanningSequence.Action.class
                )
        )) {

            throw new IllegalArgumentException(
                    "Handling information is required "
                            + "for every transportation action"
            );
        }

        List<TemporalPlanningRangeRequest.Stop> stops =
                sequence.stops()
                        .stream()

                        .map(stop -> {

                            StopHandling stopHandling =
                                    handling.get(stop.action());

                            return new TemporalPlanningRangeRequest.Stop(

                                    stop.reference(),

                                    stop.serviceWindow(),

                                    stopHandling.estimate(),

                                    stopHandling
                                            .undeterminedActivities()
                            );
                        })

                        .toList();

        var request = new TemporalPlanningRangeRequest(

                initialArrivalAt,

                stops,

                transferEstimates
        );

        var assessment =
                TemporalPlanningRangeAssessment.evaluate(
                        request
                );

        return new Assessment(
                sequence,
                assessment
        );
    }
}