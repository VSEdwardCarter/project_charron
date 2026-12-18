package com.charron.api.temporal.domain;

import com.charron.api.common.measurement.DurationRange;

import java.util.Objects;

public final class TemporalScheduleRangeAssessment {

    public enum Status {

        ROBUSTLY_FEASIBLE,

        CONDITIONALLY_FEASIBLE,

        INFEASIBLE
    }

    private final TemporalScheduleRangeRequest request;

    private final TemporalScheduleAssessment
            minimumAssessment;

    private final TemporalScheduleAssessment
            maximumAssessment;

    private TemporalScheduleRangeAssessment(

            TemporalScheduleRangeRequest request,

            TemporalScheduleAssessment minimumAssessment,

            TemporalScheduleAssessment maximumAssessment

    ) {

        this.request = request;

        this.minimumAssessment = minimumAssessment;

        this.maximumAssessment = maximumAssessment;
    }

    public static TemporalScheduleRangeAssessment evaluate(
            TemporalScheduleRangeRequest request
    ) {

        Objects.requireNonNull(request);

        var minimum = TemporalScheduleAssessment.evaluate(
                request.minimumSchedule()
        );

        var maximum = TemporalScheduleAssessment.evaluate(
                request.maximumSchedule()
        );

        return new TemporalScheduleRangeAssessment(
                request,
                minimum,
                maximum
        );
    }

    public TemporalScheduleRangeRequest request() {

        return request;
    }

    public TemporalScheduleAssessment minimumAssessment() {

        return minimumAssessment;
    }

    public TemporalScheduleAssessment maximumAssessment() {

        return maximumAssessment;
    }

    public Status status() {

        if (!minimumAssessment.satisfiesAllServiceWindows()) {

            return Status.INFEASIBLE;
        }

        if (maximumAssessment.satisfiesAllServiceWindows()) {

            return Status.ROBUSTLY_FEASIBLE;
        }

        return Status.CONDITIONALLY_FEASIBLE;
    }

    public DurationRange elapsedDurationRange() {

        return new DurationRange(
                minimumAssessment.totalElapsedDuration(),
                maximumAssessment.totalElapsedDuration()
        );
    }

    public DurationRange maximumLatenessRange() {

        return new DurationRange(
                minimumAssessment.maximumLatenessDuration(),
                maximumAssessment.maximumLatenessDuration()
        );
    }
}