package com.charron.api.planning.domain;

import com.charron.api.loading.domain.CargoSpatialFeasibility;
import com.charron.api.loading.domain.LoadCargoPlacement;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

public final class ShipmentSequenceLoadingTransitionAssessment {

    // ========================================================
    // Transition classifications
    // ========================================================

    public enum Status {

        NO_RETAINED_CARGO,

        RETAINED_POSITIONS_UNCHANGED,

        RETAINED_POSITIONS_CHANGED,

        INDETERMINATE
    }

    // ========================================================
    // Placement position identity
    // ========================================================

    public record Position(

            UUID cargoSpaceId,

            long xMm,

            long yMm,

            long zMm,

            CargoSpatialFeasibility.Orientation orientation

    ) {

        public Position {

            Objects.requireNonNull(cargoSpaceId);

            Objects.requireNonNull(orientation);

            if (xMm < 0 || yMm < 0 || zMm < 0) {

                throw new IllegalArgumentException(
                        "Placement coordinates cannot be negative"
                );
            }
        }

        public static Position from(
                LoadCargoPlacement loadPlacement
        ) {

            var placement = loadPlacement.placement();

            return new Position(

                    placement.cargoSpaceId(),

                    placement.xMm(),

                    placement.yMm(),

                    placement.zMm(),

                    placement.orientation()
            );
        }
    }

    // ========================================================
    // Retained shipment cargo comparison
    // ========================================================

    public record RetainedLineComparison(

            UUID shipmentId,

            UUID shipmentCargoId,

            UUID cargoId,

            long quantity,

            long unchangedPositions

    ) {

        public RetainedLineComparison {

            Objects.requireNonNull(shipmentId);

            Objects.requireNonNull(shipmentCargoId);

            Objects.requireNonNull(cargoId);

            if (quantity <= 0) {

                throw new IllegalArgumentException(
                        "Retained cargo quantity must be positive"
                );
            }

            if (unchangedPositions < 0

                    || unchangedPositions > quantity) {

                throw new IllegalArgumentException(
                        "Unchanged position count is invalid"
                );
            }
        }

        public long changedPositions() {

            return quantity - unchangedPositions;
        }

        public boolean hasChangedPositions() {

            return changedPositions() > 0;
        }
    }

    // ========================================================
    // Stop-specific loading transition
    // ========================================================

    public record StopTransition(

            ShipmentSequenceSpatialAssessment
                    .StopSpatialAssessment spatialAssessment,

            Set<UUID> retainedShipmentIds,

            Status status,

            List<RetainedLineComparison> retainedLines

    ) {

        public StopTransition {

            Objects.requireNonNull(spatialAssessment);

            retainedShipmentIds = Set.copyOf(
                    retainedShipmentIds
            );

            Objects.requireNonNull(status);

            retainedLines = List.copyOf(retainedLines);
        }

        public ShipmentPlanningSequence.Stop stop() {

            return spatialAssessment.stop();
        }

        public OptionalLong changedRetainedPositionCount() {

            if (status == Status.INDETERMINATE) {

                return OptionalLong.empty();
            }

            long count = 0L;

            for (var comparison : retainedLines) {

                count = Math.addExact(

                        count,

                        comparison.changedPositions()
                );
            }

            return OptionalLong.of(count);
        }

        public OptionalLong unchangedRetainedPositionCount() {

            if (status == Status.INDETERMINATE) {

                return OptionalLong.empty();
            }

            long count = 0L;

            for (var comparison : retainedLines) {

                count = Math.addExact(

                        count,

                        comparison.unchangedPositions()
                );
            }

            return OptionalLong.of(count);
        }

        public boolean indicatesReconfiguration() {

            return status ==
                    Status.RETAINED_POSITIONS_CHANGED;
        }
    }

    // ========================================================
    // Sequence transition assessment
    // ========================================================

    private final ShipmentSequenceSpatialAssessment
            spatialAssessment;

    private final List<StopTransition> stops;

    private ShipmentSequenceLoadingTransitionAssessment(

            ShipmentSequenceSpatialAssessment spatialAssessment,

            List<StopTransition> stops

    ) {

        this.spatialAssessment = Objects.requireNonNull(
                spatialAssessment
        );

        this.stops = List.copyOf(stops);
    }

    // ========================================================
    // Transition derivation
    // ========================================================

    public static ShipmentSequenceLoadingTransitionAssessment
    assess(

            ShipmentSequenceSpatialAssessment spatialAssessment

    ) {

        Objects.requireNonNull(
                spatialAssessment,
                "Spatial assessment is required"
        );

        List<StopTransition> transitions =
                new ArrayList<>();

        for (var stop : spatialAssessment.stops()) {

            transitions.add(
                    compareStop(stop)
            );
        }

        return new ShipmentSequenceLoadingTransitionAssessment(

                spatialAssessment,

                transitions
        );
    }

    // ========================================================
    // Compare arrangements at an operational stop
    // ========================================================

    private static StopTransition compareStop(

            ShipmentSequenceSpatialAssessment
                    .StopSpatialAssessment stop

    ) {

        Set<UUID> retainedShipments = new HashSet<>(

                stop.before()
                        .cargoState()
                        .shipmentsAboard()
        );

        retainedShipments.retainAll(

                stop.after()
                        .cargoState()
                        .shipmentsAboard()
        );

        if (retainedShipments.isEmpty()) {

            return new StopTransition(

                    stop,

                    retainedShipments,

                    Status.NO_RETAINED_CARGO,

                    List.of()
            );
        }

        if (

                stop.before().status() !=
                        ShipmentSequenceSpatialAssessment
                                .Status.FITS

                        || stop.after().status() !=
                        ShipmentSequenceSpatialAssessment
                                .Status.FITS

        ) {

            return new StopTransition(

                    stop,

                    retainedShipments,

                    Status.INDETERMINATE,

                    List.of()
            );
        }

        List<ShipmentSequenceCargoContext.CargoLine>
                retainedCargo =

                stop.before()
                        .cargoState()
                        .cargoLines()
                        .stream()

                        .filter(line ->

                                retainedShipments.contains(
                                        line.shipmentId()
                                )
                        )

                        .toList();

        Map<UUID, Set<Position>> beforePositions =
                indexRetainedPositions(

                        retainedCargo,

                        stop.before().placements()
                );

        Map<UUID, Set<Position>> afterPositions =
                indexRetainedPositions(

                        retainedCargo,

                        stop.after().placements()
                );

        List<RetainedLineComparison> comparisons =
                new ArrayList<>();

        boolean changed = false;

        for (var line : retainedCargo) {

            Set<Position> before = beforePositions
                    .getOrDefault(

                            line.shipmentCargoId(),

                            Set.of()
                    );

            Set<Position> after = afterPositions
                    .getOrDefault(

                            line.shipmentCargoId(),

                            Set.of()
                    );

            if (

                    before.size() != line.quantity()

                            || after.size() != line.quantity()

            ) {

                throw new IllegalStateException(
                        "Validated placement count does not "
                                + "match retained cargo quantity"
                );
            }

            Set<Position> unchanged =
                    new HashSet<>(before);

            unchanged.retainAll(after);

            var comparison = new RetainedLineComparison(

                    line.shipmentId(),

                    line.shipmentCargoId(),

                    line.cargoId(),

                    line.quantity(),

                    unchanged.size()
            );

            comparisons.add(comparison);

            if (comparison.hasChangedPositions()) {

                changed = true;
            }
        }

        return new StopTransition(

                stop,

                retainedShipments,

                changed

                        ? Status.RETAINED_POSITIONS_CHANGED

                        : Status.RETAINED_POSITIONS_UNCHANGED,

                comparisons
        );
    }

    // ========================================================
    // Placement indexing
    //
    // Units belonging to the same shipment cargo line are
    // treated as interchangeable. Their generated unit
    // indexes do not establish physical item identities.
    // ========================================================

    private static Map<UUID, Set<Position>>
    indexRetainedPositions(

            List<ShipmentSequenceCargoContext.CargoLine>
                    retainedCargo,

            List<LoadCargoPlacement> placements

    ) {

        Map<UUID, ShipmentSequenceCargoContext.CargoLine>
                retainedById = new HashMap<>();

        for (var line : retainedCargo) {

            retainedById.put(

                    line.shipmentCargoId(),

                    line
            );
        }

        Map<UUID, Set<Position>> indexed =
                new HashMap<>();

        for (LoadCargoPlacement placement : placements) {

            UUID lineId = placement.loadCargoLineId();

            var retainedLine = retainedById.get(lineId);

            if (retainedLine == null) {

                continue;
            }

            if (!retainedLine.cargoId().equals(
                    placement.cargoId()
            )) {

                throw new IllegalStateException(
                        "Placement cargo identity does not "
                                + "match the retained cargo line"
                );
            }

            Set<Position> positions =
                    indexed.computeIfAbsent(

                            lineId,

                            ignored -> new HashSet<>()
                    );

            if (!positions.add(
                    Position.from(placement)
            )) {

                throw new IllegalStateException(
                        "Duplicate retained cargo position"
                );
            }
        }

        return indexed;
    }

    // ========================================================
    // Conditional handling assumptions
    // ========================================================

    public Map<

            ShipmentPlanningSequence.Action,

            ShipmentSequenceHandlingResolver.Applicability

            > selectedArrangementReconfigurationAssumptions(

            ShipmentSequenceHandlingResolver.CargoScope cargoScope

    ) {

        Objects.requireNonNull(cargoScope);

        Map<

                ShipmentPlanningSequence.Action,

                ShipmentSequenceHandlingResolver.Applicability

                > assumptions =
                new EnumMap<>(
                        ShipmentPlanningSequence.Action.class
                );

        for (var stop : stops) {

            var applicability = switch (stop.status()) {

                case NO_RETAINED_CARGO ->

                        cargoScope ==
                                ShipmentSequenceHandlingResolver
                                        .CargoScope
                                        .PLANNED_SHIPMENTS_ONLY

                                ? ShipmentSequenceHandlingResolver
                                .Applicability.NOT_REQUIRED

                                : ShipmentSequenceHandlingResolver
                                .Applicability.UNDETERMINED;

                case RETAINED_POSITIONS_CHANGED ->

                        ShipmentSequenceHandlingResolver
                                .Applicability.REQUIRED;

                case RETAINED_POSITIONS_UNCHANGED,
                     INDETERMINATE ->

                        ShipmentSequenceHandlingResolver
                                .Applicability.UNDETERMINED;
            };

            assumptions.put(

                    stop.stop().action(),

                    applicability
            );
        }

        return Map.copyOf(assumptions);
    }

    // ========================================================
    // Assessment access
    // ========================================================

    public ShipmentSequenceSpatialAssessment
    spatialAssessment() {

        return spatialAssessment;
    }

    public ShipmentPlanningSequence sequence() {

        return spatialAssessment.sequence();
    }

    public List<StopTransition> stops() {

        return stops;
    }

    public StopTransition stop(
            ShipmentPlanningSequence.Action action
    ) {

        Objects.requireNonNull(action);

        return stops.stream()

                .filter(stop ->
                        stop.stop().action() == action
                )

                .findFirst()

                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Action is not part of sequence"
                        )
                );
    }

    public List<StopTransition> reconfigurationStops() {

        return stops.stream()

                .filter(
                        StopTransition::indicatesReconfiguration
                )

                .toList();
    }

    public boolean hasIndeterminateTransitions() {

        return stops.stream()

                .anyMatch(stop ->

                        stop.status() ==
                                Status.INDETERMINATE
                );
    }
}