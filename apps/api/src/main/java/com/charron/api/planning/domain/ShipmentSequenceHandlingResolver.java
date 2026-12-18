package com.charron.api.planning.domain;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.StopHandlingRangeEstimate;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceTemporalPlanner.StopHandling;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class ShipmentSequenceHandlingResolver {

    private ShipmentSequenceHandlingResolver() {
    }

    public enum Applicability {

        REQUIRED,

        NOT_REQUIRED,

        UNDETERMINED
    }

    public enum VisitContinuity {

        CONTINUOUS_VISIT,

        SEPARATE_VISIT,

        UNDETERMINED
    }

    public enum CargoScope {

        PLANNED_SHIPMENTS_ONLY,

        ADDITIONAL_CARGO_UNCONFIRMED
    }

    public record Assumptions(

            CargoScope cargoScope,

            Map<Action, VisitContinuity>
            visitContinuityByAction,

            Map<Action, Applicability>
            reconfigurationByAction

    ) {

        public Assumptions {

            Objects.requireNonNull(cargoScope);

            visitContinuityByAction = Map.copyOf(
                    Objects.requireNonNull(
                            visitContinuityByAction
                    )
            );

            reconfigurationByAction = Map.copyOf(
                    Objects.requireNonNull(
                            reconfigurationByAction
                    )
            );
        }
    }

    // ========================================================
    // Handling estimate resolution
    // ========================================================

    public static Map<Action, StopHandling> resolve(

            ShipmentSequenceOperationalContext context,

            HandlingDurationProfile organizationProfile,

            Map<UUID, HandlingDurationProfile>
                    locationProfiles,

            Map<Action, HandlingDurationProfile>
                    fallbackProfiles,

            Assumptions assumptions

    ) {

        Objects.requireNonNull(context);
        Objects.requireNonNull(organizationProfile);
        Objects.requireNonNull(assumptions);

        var locations = Map.copyOf(
                Objects.requireNonNull(locationProfiles)
        );

        var fallbacks = Map.copyOf(
                Objects.requireNonNull(fallbackProfiles)
        );

        validateVisitAssumptions(
                context,
                assumptions
        );

        Map<Action, StopHandling> resolved =
                new EnumMap<>(Action.class);

        for (var stop : context.stops()) {

            EnumSet<Activity> required =
                    EnumSet.noneOf(Activity.class);

            EnumSet<Activity> undetermined =
                    EnumSet.noneOf(Activity.class);

            switch (stop.stop().operation()) {

                case PICKUP ->
                        required.add(Activity.LOADING);

                case DELIVERY ->
                        required.add(Activity.UNLOADING);
            }

            classify(

                    Activity.LOCATION_PROCESSING,

                    facilityProcessing(
                            stop,
                            assumptions
                    ),

                    required,

                    undetermined
            );

            classify(

                    Activity.LOAD_RECONFIGURATION,

                    reconfiguration(
                            stop,
                            assumptions
                    ),

                    required,

                    undetermined
            );

            var estimate =
                    StopHandlingRangeEstimate.resolve(

                            required,

                            locations.getOrDefault(

                                    stop.stop().locationId(),

                                    HandlingDurationProfile.empty()
                            ),

                            organizationProfile,

                            fallbacks.getOrDefault(

                                    stop.stop().action(),

                                    HandlingDurationProfile.empty()
                            )
                    );

            resolved.put(

                    stop.stop().action(),

                    new StopHandling(

                            estimate,

                            undetermined
                    )
            );
        }

        return Map.copyOf(resolved);
    }

    // ========================================================
    // Facility processing
    // ========================================================

    private static Applicability facilityProcessing(

            ShipmentSequenceOperationalContext.StopContext
                    stop,

            Assumptions assumptions

    ) {

        if (stop.startsNewLocationGroup()) {

            return Applicability.REQUIRED;
        }

        VisitContinuity continuity =
                assumptions.visitContinuityByAction()
                        .getOrDefault(

                                stop.stop().action(),

                                VisitContinuity.UNDETERMINED
                        );

        return switch (continuity) {

            case CONTINUOUS_VISIT ->
                    Applicability.NOT_REQUIRED;

            case SEPARATE_VISIT ->
                    Applicability.REQUIRED;

            case UNDETERMINED ->
                    Applicability.UNDETERMINED;
        };
    }

    // ========================================================
    // Cargo reconfiguration
    // ========================================================

    private static Applicability reconfiguration(

            ShipmentSequenceOperationalContext.StopContext
                    stop,

            Assumptions assumptions

    ) {

        Applicability explicit =
                assumptions.reconfigurationByAction()
                        .get(stop.stop().action());

        if (explicit != null) {

            return explicit;
        }

        if (assumptions.cargoScope()
                == CargoScope.ADDITIONAL_CARGO_UNCONFIRMED) {

            return Applicability.UNDETERMINED;
        }

        if (stop.otherPlannedShipmentRemainsAboard()) {

            return Applicability.UNDETERMINED;
        }

        return Applicability.NOT_REQUIRED;
    }

    // ========================================================
    // Applicability classification
    // ========================================================

    private static void classify(

            Activity activity,

            Applicability applicability,

            EnumSet<Activity> required,

            EnumSet<Activity> undetermined

    ) {

        switch (applicability) {

            case REQUIRED ->
                    required.add(activity);

            case UNDETERMINED ->
                    undetermined.add(activity);

            case NOT_REQUIRED -> {
                // Activity contributes no service duration.
            }
        }
    }

    // ========================================================
    // Validation
    // ========================================================

    private static void validateVisitAssumptions(

            ShipmentSequenceOperationalContext context,

            Assumptions assumptions

    ) {

        for (Action action :
                assumptions.visitContinuityByAction()
                        .keySet()) {

            var stop = context.stop(action);

            if (stop.startsNewLocationGroup()) {

                throw new IllegalArgumentException(
                        "Visit continuity can only be specified "
                                + "for consecutive actions "
                                + "at the same operational location"
                );
            }
        }
    }
}