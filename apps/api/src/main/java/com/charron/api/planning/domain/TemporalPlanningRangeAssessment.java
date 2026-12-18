package com.charron.api.planning.domain;

import com.charron.api.handling.domain
        .StopHandlingDurationEstimate.Activity;

import com.charron.api.temporal.domain
        .TemporalScheduleRangeAssessment;

import com.charron.api.temporal.domain
        .TemporalScheduleRangeRequest;

import com.charron.api.travel.domain
        .TravelDurationRangeEstimate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class TemporalPlanningRangeAssessment {

    public enum Status {

        ROBUSTLY_FEASIBLE,

        CONDITIONALLY_FEASIBLE,

        INFEASIBLE,

        UNEVALUABLE
    }

    public record MissingHandlingEstimate(

            String stopReference,

            Activity activity

    ) {
    }

    public record UndeterminedHandlingActivity(

            String stopReference,

            Activity activity

    ) {
    }

    public record MissingTransferEstimate(

            String departureStopReference,

            String arrivalStopReference

    ) {
    }

    private final TemporalPlanningRangeRequest request;

    private final List<MissingHandlingEstimate>
            missingHandlingEstimates;

    private final List<UndeterminedHandlingActivity>
            undeterminedHandlingActivities;

    private final List<MissingTransferEstimate>
            missingTransferEstimates;

    private final Optional<TemporalScheduleRangeAssessment>
            scheduleAssessment;

    private TemporalPlanningRangeAssessment(

            TemporalPlanningRangeRequest request,

            List<MissingHandlingEstimate>
                    missingHandlingEstimates,

            List<UndeterminedHandlingActivity>
                    undeterminedHandlingActivities,

            List<MissingTransferEstimate>
                    missingTransferEstimates,

            Optional<TemporalScheduleRangeAssessment>
                    scheduleAssessment

    ) {

        this.request = request;

        this.missingHandlingEstimates =
                List.copyOf(missingHandlingEstimates);

        this.undeterminedHandlingActivities =
                List.copyOf(undeterminedHandlingActivities);

        this.missingTransferEstimates =
                List.copyOf(missingTransferEstimates);

        this.scheduleAssessment = scheduleAssessment;
    }

    // ========================================================
    // Planning assessment
    // ========================================================

    public static TemporalPlanningRangeAssessment evaluate(
            TemporalPlanningRangeRequest request
    ) {

        Objects.requireNonNull(request);

        List<MissingHandlingEstimate> missingHandling =
                new ArrayList<>();

        List<UndeterminedHandlingActivity>
                undeterminedHandling = new ArrayList<>();

        List<MissingTransferEstimate> missingTransfers =
                new ArrayList<>();

        for (var stop : request.stops()) {

            for (Activity activity :
                    stop.handlingEstimate().missingActivities()) {

                missingHandling.add(
                        new MissingHandlingEstimate(
                                stop.reference(),
                                activity
                        )
                );
            }

            for (Activity activity : Activity.values()) {

                if (stop.undeterminedActivities()
                        .contains(activity)) {

                    undeterminedHandling.add(
                            new UndeterminedHandlingActivity(
                                    stop.reference(),
                                    activity
                            )
                    );
                }
            }
        }

        for (int i = 0;
             i < request.transferEstimates().size();
             i++) {

            if (request.transferEstimates().get(i).isEmpty()) {

                missingTransfers.add(
                        new MissingTransferEstimate(

                                request.stops()
                                        .get(i)
                                        .reference(),

                                request.stops()
                                        .get(i + 1)
                                        .reference()
                        )
                );
            }
        }

        if (!missingHandling.isEmpty()

                || !undeterminedHandling.isEmpty()

                || !missingTransfers.isEmpty()) {

            return new TemporalPlanningRangeAssessment(

                    request,

                    missingHandling,

                    undeterminedHandling,

                    missingTransfers,

                    Optional.empty()
            );
        }

        var scheduleRequest =
                new TemporalScheduleRangeRequest(

                        request.initialArrivalAt(),

                        request.stops()
                                .stream()

                                .map(stop ->
                                        new TemporalScheduleRangeRequest.Stop(

                                                stop.reference(),

                                                stop.serviceWindow(),

                                                stop.handlingEstimate()
                                                        .totalServiceDuration()
                                                        .orElseThrow()
                                        )
                                )

                                .toList(),

                        request.transferEstimates()
                                .stream()

                                .map(Optional::orElseThrow)

                                .map(
                                        TravelDurationRangeEstimate
                                                ::durationRange
                                )

                                .toList()
                );

        var assessment =
                TemporalScheduleRangeAssessment.evaluate(
                        scheduleRequest
                );

        return new TemporalPlanningRangeAssessment(

                request,

                missingHandling,

                undeterminedHandling,

                missingTransfers,

                Optional.of(assessment)
        );
    }

    // ========================================================
    // Assessment results
    // ========================================================

    public TemporalPlanningRangeRequest request() {

        return request;
    }

    public List<MissingHandlingEstimate>
    missingHandlingEstimates() {

        return missingHandlingEstimates;
    }

    public List<UndeterminedHandlingActivity>
    undeterminedHandlingActivities() {

        return undeterminedHandlingActivities;
    }

    public List<MissingTransferEstimate>
    missingTransferEstimates() {

        return missingTransferEstimates;
    }

    public Optional<TemporalScheduleRangeAssessment>
    scheduleAssessment() {

        return scheduleAssessment;
    }

    public boolean isEvaluable() {

        return scheduleAssessment.isPresent();
    }

    public Status status() {

        if (scheduleAssessment.isEmpty()) {

            return Status.UNEVALUABLE;
        }

        return switch (
                scheduleAssessment.orElseThrow().status()
                ) {

            case ROBUSTLY_FEASIBLE ->
                    Status.ROBUSTLY_FEASIBLE;

            case CONDITIONALLY_FEASIBLE ->
                    Status.CONDITIONALLY_FEASIBLE;

            case INFEASIBLE ->
                    Status.INFEASIBLE;
        };
    }
}