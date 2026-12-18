package com.charron.api.planning.domain;

import com.charron.api.handling.domain.StopHandlingDurationEstimate;
import com.charron.api.temporal.domain.TemporalScheduleAssessment;
import com.charron.api.temporal.domain.TemporalScheduleRequest;
import com.charron.api.temporal.domain.TemporalStop;
import com.charron.api.travel.domain.TravelDurationEstimate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class TemporalPlanningAssessment {

    public enum Status {

        SATISFIES_WINDOWS,

        VIOLATES_WINDOWS,

        UNEVALUABLE
    }

    public record MissingHandlingEstimate(

            String stopReference,

            StopHandlingDurationEstimate.Activity activity

    ) {
    }

    public record MissingTransferEstimate(

            String departureStopReference,

            String arrivalStopReference

    ) {
    }

    private final TemporalPlanningRequest request;

    private final List<MissingHandlingEstimate>
            missingHandlingEstimates;

    private final List<MissingTransferEstimate>
            missingTransferEstimates;

    private final Optional<TemporalScheduleAssessment>
            scheduleAssessment;

    private TemporalPlanningAssessment(

            TemporalPlanningRequest request,

            List<MissingHandlingEstimate> missingHandlingEstimates,

            List<MissingTransferEstimate> missingTransferEstimates,

            Optional<TemporalScheduleAssessment> scheduleAssessment

    ) {

        this.request = request;

        this.missingHandlingEstimates =
                List.copyOf(missingHandlingEstimates);

        this.missingTransferEstimates =
                List.copyOf(missingTransferEstimates);

        this.scheduleAssessment = scheduleAssessment;
    }

    // ========================================================
    // Planning assessment
    // ========================================================

    public static TemporalPlanningAssessment evaluate(
            TemporalPlanningRequest request
    ) {

        Objects.requireNonNull(request);

        List<MissingHandlingEstimate> missingHandling =
                new ArrayList<>();

        List<MissingTransferEstimate> missingTransfers =
                new ArrayList<>();

        for (var stop : request.stops()) {

            for (var activity :
                    stop.handlingEstimate().missingActivities()) {

                missingHandling.add(
                        new MissingHandlingEstimate(
                                stop.reference(),
                                activity
                        )
                );
            }
        }

        for (int i = 0;
             i < request.transferEstimates().size();
             i++) {

            if (request.transferEstimates().get(i).isEmpty()) {

                missingTransfers.add(
                        new MissingTransferEstimate(
                                request.stops().get(i).reference(),
                                request.stops().get(i + 1).reference()
                        )
                );
            }
        }

        if (!missingHandling.isEmpty()
                || !missingTransfers.isEmpty()) {

            return new TemporalPlanningAssessment(
                    request,
                    missingHandling,
                    missingTransfers,
                    Optional.empty()
            );
        }

        List<TemporalStop> temporalStops =
                request.stops()
                        .stream()
                        .map(stop -> new TemporalStop(
                                stop.reference(),
                                stop.serviceWindow(),
                                stop.handlingEstimate()
                                        .totalServiceDuration()
                                        .orElseThrow()
                        ))
                        .toList();

        List<Duration> transferDurations =
                request.transferEstimates()
                        .stream()
                        .map(Optional::orElseThrow)
                        .map(TravelDurationEstimate::duration)
                        .toList();

        TemporalScheduleRequest scheduleRequest =
                new TemporalScheduleRequest(
                        request.initialArrivalAt(),
                        temporalStops,
                        transferDurations
                );

        TemporalScheduleAssessment assessment =
                TemporalScheduleAssessment.evaluate(
                        scheduleRequest
                );

        return new TemporalPlanningAssessment(
                request,
                missingHandling,
                missingTransfers,
                Optional.of(assessment)
        );
    }

    // ========================================================
    // Assessment results
    // ========================================================

    public TemporalPlanningRequest request() {

        return request;
    }

    public List<MissingHandlingEstimate>
    missingHandlingEstimates() {

        return missingHandlingEstimates;
    }

    public List<MissingTransferEstimate>
    missingTransferEstimates() {

        return missingTransferEstimates;
    }

    public Optional<TemporalScheduleAssessment>
    scheduleAssessment() {

        return scheduleAssessment;
    }

    public Status status() {

        if (scheduleAssessment.isEmpty()) {

            return Status.UNEVALUABLE;
        }

        return scheduleAssessment.orElseThrow()
                .satisfiesAllServiceWindows()

                ? Status.SATISFIES_WINDOWS

                : Status.VIOLATES_WINDOWS;
    }

    public boolean isEvaluable() {

        return scheduleAssessment.isPresent();
    }
}