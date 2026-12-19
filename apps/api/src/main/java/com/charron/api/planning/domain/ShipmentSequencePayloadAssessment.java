package com.charron.api.planning.domain;

import com.charron.api.common.measurement.Weight;
import com.charron.api.loading.domain.LoadWeightFeasibility;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class ShipmentSequencePayloadAssessment {

    // ========================================================
    // Cargo weight evidence
    // ========================================================

    public record PayloadState(

            ShipmentSequenceCargoContext.CargoState cargoState,

            List<ShipmentSequenceCargoContext.CargoLine>
            cargoLinesWithoutWeight,

            LoadWeightFeasibility.AggregateResult assessment

    ) {

        public PayloadState {

            Objects.requireNonNull(cargoState);

            cargoLinesWithoutWeight = List.copyOf(
                    Objects.requireNonNull(
                            cargoLinesWithoutWeight
                    )
            );

            Objects.requireNonNull(assessment);
        }

        public LoadWeightFeasibility.Status status() {

            return assessment.status();
        }

        public BigInteger knownWeightGrams() {

            return assessment.knownWeightGrams();
        }

        public Optional<BigInteger> totalWeightGrams() {

            return Optional.ofNullable(
                    assessment.totalWeightGrams()
            );
        }

        public Optional<Weight> remainingPayload() {

            return Optional.ofNullable(
                    assessment.remainingPayload()
            );
        }

        public Set<UUID> shipmentsWithoutCargoComposition() {

            return cargoState
                    .shipmentsWithoutCargoComposition();
        }

        public boolean hasCompleteWeightInformation() {

            return cargoLinesWithoutWeight.isEmpty()

                    && shipmentsWithoutCargoComposition()
                    .isEmpty();
        }
    }

    // ========================================================
    // Stop-specific payload assessment
    // ========================================================

    public record StopPayloadAssessment(

            ShipmentSequenceCargoContext.StopCargoContext
            cargoContext,

            PayloadState before,

            PayloadState after

    ) {

        public StopPayloadAssessment {

            Objects.requireNonNull(cargoContext);

            Objects.requireNonNull(before);

            Objects.requireNonNull(after);

            if (!cargoContext.cargoBefore().equals(
                    before.cargoState()
            )) {

                throw new IllegalArgumentException(
                        "Payload before stop does not match "
                                + "the planned cargo state"
                );
            }

            if (!cargoContext.cargoAfter().equals(
                    after.cargoState()
            )) {

                throw new IllegalArgumentException(
                        "Payload after stop does not match "
                                + "the planned cargo state"
                );
            }
        }

        public ShipmentPlanningSequence.Stop stop() {

            return cargoContext.stop();
        }
    }

    // ========================================================
    // Sequence assessment
    // ========================================================

    private final ShipmentSequenceCargoContext cargoContext;

    private final Weight availablePayload;

    private final List<StopPayloadAssessment> stops;

    private ShipmentSequencePayloadAssessment(

            ShipmentSequenceCargoContext cargoContext,

            Weight availablePayload,

            List<StopPayloadAssessment> stops

    ) {

        this.cargoContext = Objects.requireNonNull(
                cargoContext
        );

        this.availablePayload = availablePayload;

        this.stops = List.copyOf(stops);
    }

    // ========================================================
    // Assessment derivation
    // ========================================================

    public static ShipmentSequencePayloadAssessment assess(

            ShipmentSequenceCargoContext cargoContext,

            Map<UUID, Weight> cargoUnitWeights,

            Weight availablePayload

    ) {

        Objects.requireNonNull(
                cargoContext,
                "Shipment sequence cargo context is required"
        );

        Map<UUID, Weight> weights = Map.copyOf(
                Objects.requireNonNull(
                        cargoUnitWeights,
                        "Cargo unit weights are required"
                )
        );

        List<StopPayloadAssessment> stops =
                new ArrayList<>();

        PayloadState previous = null;

        for (var cargoStop : cargoContext.stops()) {

            PayloadState before = previous == null

                    ? evaluateState(

                    cargoStop.cargoBefore(),

                    weights,

                    availablePayload
            )

                    : previous;

            PayloadState after = evaluateState(

                    cargoStop.cargoAfter(),

                    weights,

                    availablePayload
            );

            stops.add(
                    new StopPayloadAssessment(

                            cargoStop,

                            before,

                            after
                    )
            );

            previous = after;
        }

        return new ShipmentSequencePayloadAssessment(

                cargoContext,

                availablePayload,

                stops
        );
    }

    // ========================================================
    // Cargo state weight evaluation
    // ========================================================

    private static PayloadState evaluateState(

            ShipmentSequenceCargoContext.CargoState cargoState,

            Map<UUID, Weight> cargoUnitWeights,

            Weight availablePayload

    ) {

        BigInteger knownWeightGrams = BigInteger.ZERO;

        List<ShipmentSequenceCargoContext.CargoLine>
                unknownWeightLines = new ArrayList<>();

        for (var line : cargoState.cargoLines()) {

            Weight unitWeight = cargoUnitWeights.get(
                    line.cargoId()
            );

            if (unitWeight == null) {

                unknownWeightLines.add(line);

                continue;
            }

            BigInteger lineWeight = BigInteger

                    .valueOf(unitWeight.grams())

                    .multiply(
                            BigInteger.valueOf(
                                    line.quantity()
                            )
                    );

            knownWeightGrams =
                    knownWeightGrams.add(lineWeight);
        }

        // Both missing cargo weights and unspecified shipment
        // composition prevent a complete weight assessment.
        //
        // The aggregate evaluator receives the total number
        // of unresolved weight contributions. The two sources
        // of uncertainty remain distinct in PayloadState.

        long unresolvedWeightContributions =
                Math.addExact(

                        (long) unknownWeightLines.size(),

                        (long) cargoState
                                .shipmentsWithoutCargoComposition()
                                .size()
                );

        var assessment = LoadWeightFeasibility.evaluateAggregate(

                knownWeightGrams,

                unresolvedWeightContributions,

                availablePayload
        );

        return new PayloadState(

                cargoState,

                unknownWeightLines,

                assessment
        );
    }

    // ========================================================
    // Assessment access
    // ========================================================

    public ShipmentSequenceCargoContext cargoContext() {

        return cargoContext;
    }

    public ShipmentPlanningSequence sequence() {

        return cargoContext.sequence();
    }

    public Optional<Weight> availablePayload() {

        return Optional.ofNullable(
                availablePayload
        );
    }

    public List<StopPayloadAssessment> stops() {

        return stops;
    }

    public StopPayloadAssessment stop(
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

    // ========================================================
    // Aggregate sequence feasibility
    // ========================================================

    public LoadWeightFeasibility.Status status() {

        boolean indeterminate = false;

        for (var stop : stops) {

            var status = stop.after().status();

            if (status ==
                    LoadWeightFeasibility.Status.EXCEEDS_CAPACITY) {

                return LoadWeightFeasibility.Status
                        .EXCEEDS_CAPACITY;
            }

            if (status ==
                    LoadWeightFeasibility.Status.INDETERMINATE) {

                indeterminate = true;
            }
        }

        return indeterminate

                ? LoadWeightFeasibility.Status.INDETERMINATE

                : LoadWeightFeasibility.Status.FEASIBLE;
    }

    // ========================================================
    // Peak payload evidence
    // ========================================================

    public BigInteger peakKnownWeightGrams() {

        return stops.stream()

                .map(stop ->
                        stop.after().knownWeightGrams()
                )

                .max(BigInteger::compareTo)

                .orElse(BigInteger.ZERO);
    }

    public Optional<BigInteger> peakTotalWeightGrams() {

        if (stops.stream().anyMatch(stop ->

                !stop.after()
                        .hasCompleteWeightInformation()

        )) {

            return Optional.empty();
        }

        return Optional.of(
                peakKnownWeightGrams()
        );
    }

    public Optional<Weight> minimumRemainingPayload() {

        if (status() != LoadWeightFeasibility.Status.FEASIBLE) {

            return Optional.empty();
        }

        return stops.stream()

                .map(stop ->
                        stop.after().remainingPayload()
                                .orElseThrow()
                )

                .min((first, second) ->

                        Long.compare(
                                first.grams(),
                                second.grams()
                        )
                );
    }

    public List<StopPayloadAssessment> overloadedStops() {

        return stops.stream()

                .filter(stop ->

                        stop.after().status() ==
                                LoadWeightFeasibility.Status
                                        .EXCEEDS_CAPACITY
                )

                .toList();
    }
}