package com.charron.api.temporal.domain;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class TemporalScheduleAssessment {

    public enum Status {

        SATISFIES_WINDOWS,

        VIOLATES_WINDOWS
    }

    private final TemporalScheduleRequest request;

    private final List<TemporalStopAssessment> stopAssessments;

    private TemporalScheduleAssessment(

            TemporalScheduleRequest request,

            List<TemporalStopAssessment> stopAssessments

    ) {

        this.request = request;

        this.stopAssessments = List.copyOf(
                stopAssessments
        );
    }

    // ========================================================
    // Earliest schedule evaluation
    // ========================================================

    public static TemporalScheduleAssessment evaluate(
            TemporalScheduleRequest request
    ) {

        Objects.requireNonNull(
                request,
                "Temporal schedule request is required"
        );

        List<TemporalStopAssessment> assessments =
                new ArrayList<>(request.stops().size());

        Instant arrivalAt = request.initialArrivalAt();

        try {

            for (int index = 0;
                 index < request.stops().size();
                 index++) {

                TemporalStop stop =
                        request.stops().get(index);

                TemporalStopAssessment assessment =
                        new TemporalStopAssessment(
                                stop,
                                arrivalAt
                        );

                assessments.add(assessment);

                if (index < request.transferDurations().size()) {

                    Duration transferDuration =
                            request.transferDurations()
                                    .get(index);

                    arrivalAt = assessment
                            .serviceCompletionAt()
                            .plus(transferDuration);
                }
            }

        } catch (DateTimeException | ArithmeticException failure) {

            throw new IllegalArgumentException(
                    "Temporal schedule exceeds supported timestamp range",
                    failure
            );
        }

        return new TemporalScheduleAssessment(

                request,

                assessments
        );
    }

    // ========================================================
    // Schedule identity
    // ========================================================

    public TemporalScheduleRequest request() {

        return request;
    }

    public List<TemporalStopAssessment> stopAssessments() {

        return stopAssessments;
    }

    public Instant initialArrivalAt() {

        return request.initialArrivalAt();
    }

    public Instant finalCompletionAt() {

        return stopAssessments
                .getLast()
                .serviceCompletionAt();
    }

    // ========================================================
    // Duration analysis
    // ========================================================

    public Duration totalElapsedDuration() {

        return Duration.between(

                initialArrivalAt(),

                finalCompletionAt()
        );
    }

    public Duration totalTransferDuration() {

        return request.transferDurations()
                .stream()
                .reduce(
                        Duration.ZERO,
                        Duration::plus
                );
    }

    public Duration totalServiceDuration() {

        return stopAssessments
                .stream()
                .map(TemporalStopAssessment::serviceDuration)
                .reduce(
                        Duration.ZERO,
                        Duration::plus
                );
    }

    public Duration totalWaitingDuration() {

        return stopAssessments
                .stream()
                .map(TemporalStopAssessment::waitingDuration)
                .reduce(
                        Duration.ZERO,
                        Duration::plus
                );
    }

    // ========================================================
    // Service-window assessment
    // ========================================================

    public List<TemporalStopAssessment> violatedStops() {

        return stopAssessments
                .stream()
                .filter(assessment ->
                        !assessment.satisfiesServiceWindow()
                )
                .toList();
    }

    public long violatedStopCount() {

        return stopAssessments
                .stream()
                .filter(assessment ->
                        !assessment.satisfiesServiceWindow()
                )
                .count();
    }

    public Duration maximumLatenessDuration() {

        return stopAssessments
                .stream()
                .map(TemporalStopAssessment::latenessDuration)
                .max(Duration::compareTo)
                .orElse(Duration.ZERO);
    }

    public boolean satisfiesAllServiceWindows() {

        return stopAssessments
                .stream()
                .allMatch(
                        TemporalStopAssessment::satisfiesServiceWindow
                );
    }

    public Status status() {

        return satisfiesAllServiceWindows()

                ? Status.SATISFIES_WINDOWS

                : Status.VIOLATES_WINDOWS;
    }
}