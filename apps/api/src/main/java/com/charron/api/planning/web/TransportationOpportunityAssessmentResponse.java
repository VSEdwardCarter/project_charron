package com.charron.api.planning.web;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.handling.domain.HandlingDurationRangeEstimate;
import com.charron.api.handling.domain.StopHandlingRangeEstimate;
import com.charron.api.handling.domain.StopHandlingDurationEstimate.Activity;

import com.charron.api.planning.application.TransportationOpportunityAssessmentService;
import com.charron.api.planning.domain.ShipmentTransportationOpportunityAssessment;
import com.charron.api.planning.domain.ShipmentSequenceTemporalPlanner;
import com.charron.api.planning.domain.TemporalPlanningRangeAssessment;

import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.shipment.web.GeographicCompatibilityPolicyResponse;
import com.charron.api.shipment.web.ShipmentGeographicDiscoveryResponse;

import com.charron.api.temporal.domain.TemporalScheduleRangeAssessment;
import com.charron.api.temporal.domain.TemporalScheduleAssessment;

import com.charron.api.travel.domain.TravelDurationEstimate;
import com.charron.api.travel.domain.TravelDurationRangeEstimate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

public record TransportationOpportunityAssessmentResponse(

        ShipmentGeographicDiscoveryResponse.ShipmentSnapshotResponse
        referenceShipment,

        GeographicCompatibilityPolicyResponse geographicPolicy,

        Instant windowStart,

        Instant windowEnd,

        Instant initialArrivalAt,

        String scenarioBasisReference,

        TravelPolicyResponse travelPolicy,

        long organizationHandlingProfileRevision,

        ShipmentGeographicSequence.Pattern pattern,

        int totalCandidates,

        ShipmentGeographicDiscoveryResponse.StatusCounts
        geographicStatusCounts,

        int limit,

        int offset,

        List<CandidateResponse> candidates

) {

    public static TransportationOpportunityAssessmentResponse from(

            TransportationOpportunityAssessmentService.AssessmentPage page

    ) {

        Objects.requireNonNull(page);

        var discovery = page.discovery();

        var counts = page.geographicStatusCounts();

        return new TransportationOpportunityAssessmentResponse(

                ShipmentGeographicDiscoveryResponse
                        .ShipmentSnapshotResponse.from(
                                discovery.referenceShipment()
                        ),

                GeographicCompatibilityPolicyResponse.from(
                        discovery.policySnapshot()
                ),

                discovery.windowStart(),

                discovery.windowEnd(),

                page.initialArrivalAt(),

                page.scenarioBasisReference(),

                new TravelPolicyResponse(

                        page.travelPolicy().policyRevision(),

                        page.travelPolicy().isPersisted(),

                        page.travelPolicy()
                                .effectiveModel()
                                .basisReference()
                ),

                page.organizationHandlingProfile()
                        .profileRevision(),

                page.pattern(),

                page.totalCandidates(),

                new ShipmentGeographicDiscoveryResponse.StatusCounts(

                        counts.getOrDefault(
                                GeographicCompatibilityEvaluation
                                        .Status.SATISFIES_POLICY,
                                0L
                        ),

                        counts.getOrDefault(
                                GeographicCompatibilityEvaluation
                                        .Status.VIOLATES_POLICY,
                                0L
                        ),

                        counts.getOrDefault(
                                GeographicCompatibilityEvaluation
                                        .Status.UNEVALUABLE,
                                0L
                        ),

                        counts.getOrDefault(
                                GeographicCompatibilityEvaluation
                                        .Status.UNCONFIGURED,
                                0L
                        )
                ),

                page.limit(),

                page.offset(),

                page.candidates()
                        .stream()
                        .map(CandidateResponse::from)
                        .toList()
        );
    }

    // ========================================================
    // Effective travel estimation policy
    // ========================================================

    public record TravelPolicyResponse(

            long policyRevision,

            boolean persisted,

            String basisReference

    ) {
    }

    // ========================================================
    // Candidate transportation opportunities
    // ========================================================

    public record CandidateResponse(

            ShipmentGeographicDiscoveryResponse
                    .ShipmentSnapshotResponse shipment,

            ShipmentGeographicDiscoveryResponse
                    .RelationshipResponse relationship,

            ShipmentGeographicSequence
            representativeGeographicSequence,

            GeographicCompatibilityEvaluation.Status
            representativeGeographicStatus,

            List<SequenceResponse> sequences

    ) {

        public static CandidateResponse from(

                TransportationOpportunityAssessmentService
                        .CandidateAssessment candidate

        ) {

            var opportunity =
                    candidate.geographicOpportunity();

            var geographicCandidate =
                    opportunity.candidateAssessment();

            var representative =
                    opportunity.representativeEvaluation();

            return new CandidateResponse(

                    ShipmentGeographicDiscoveryResponse
                            .ShipmentSnapshotResponse.from(
                                    geographicCandidate.candidateShipment()
                            ),

                    ShipmentGeographicDiscoveryResponse
                            .RelationshipResponse.from(
                                    geographicCandidate.relationship()
                            ),

                    representative.assessment().sequence(),

                    representative.status(),

                    candidate.transportationAssessment()
                            .sequenceAssessments()
                            .stream()
                            .map(SequenceResponse::from)
                            .toList()
            );
        }
    }

    // ========================================================
    // Individual sequence assessment
    // ========================================================

    public record SequenceResponse(

            ShipmentGeographicSequence sequence,

            ShipmentGeographicDiscoveryResponse
                    .SequenceResponse geographicAssessment,

            TemporalPlanningRangeAssessment.Status temporalStatus,

            ScheduleResponse schedule,

            List<StopResponse> stops,

            List<TransferResponse> transfers,

            List<TemporalPlanningRangeAssessment.MissingHandlingEstimate>
            missingHandlingEstimates,

            List<TemporalPlanningRangeAssessment.UndeterminedHandlingActivity>
            undeterminedHandlingActivities,

            List<TemporalPlanningRangeAssessment.MissingTransferEstimate>
            missingTransferEstimates

    ) {

        public static SequenceResponse from(

                ShipmentTransportationOpportunityAssessment
                        .SequenceAssessment assessment

        ) {

            return from(
                    assessment,
                    assessment.planningAssessment()
            );
        }

        public static SequenceResponse from(

                ShipmentTransportationOpportunityAssessment
                        .SequenceAssessment assessment,

                ShipmentSequenceTemporalPlanner.Assessment
                        planningAssessment

        ) {

            Objects.requireNonNull(assessment);
            Objects.requireNonNull(planningAssessment);

            if (!assessment.operationalContext()
                    .sequence()
                    .equals(planningAssessment.sequence())) {

                throw new IllegalArgumentException(
                        "Temporal assessment must belong "
                                + "to the transportation sequence"
                );
            }

            return fromTemporal(
                    assessment,
                    planningAssessment.temporalAssessment()
            );
        }

        public static SequenceResponse from(

                ShipmentTransportationOpportunityAssessment
                        .SequenceAssessment assessment,

                com.charron.api.planning.domain
                        .ShipmentSequenceRoadTemporalAssessment
                        roadAssessment

        ) {

            Objects.requireNonNull(assessment);
            Objects.requireNonNull(roadAssessment);

            if (!assessment.operationalContext()
                    .sequence()
                    .equals(roadAssessment.sequence())) {

                throw new IllegalArgumentException(
                        "Road temporal assessment must belong "
                                + "to the transportation sequence"
                );
            }

            return fromTemporal(
                    assessment,
                    roadAssessment.refinedAssessment()
            );
        }

        private static SequenceResponse fromTemporal(

                ShipmentTransportationOpportunityAssessment
                        .SequenceAssessment assessment,

                TemporalPlanningRangeAssessment temporal

        ) {

            var request =
                    temporal.request();

            var context =
                    assessment.operationalContext();

            List<StopResponse> stops =
                    IntStream.range(
                                    0,
                                    request.stops().size()
                            )
                            .mapToObj(index -> {

                                var stop =
                                        request.stops().get(index);

                                var operationalStop =
                                        context.stops()
                                                .get(index)
                                                .stop();

                                var handling =
                                        stop.handlingEstimate();

                                return new StopResponse(

                                        stop.reference(),

                                        operationalStop.shipmentId(),

                                        operationalStop.locationId(),

                                        handling.requiredActivities(),

                                        stop.undeterminedActivities(),

                                        DurationRangeResponse.from(
                                                handling.knownServiceDuration()
                                        ),

                                        handling.resolvedActivities()
                                                .entrySet()
                                                .stream()
                                                .sorted(
                                                        java.util.Map.Entry
                                                                .comparingByKey()
                                                )
                                                .map(entry ->
                                                        HandlingActivityResponse.from(
                                                                entry.getKey(),
                                                                entry.getValue()
                                                        )
                                                )
                                                .toList()
                                );
                            })
                            .toList();

            List<TransferResponse> transfers =
                    IntStream.range(
                                    0,
                                    request.transferEstimates().size()
                            )
                            .mapToObj(index ->
                                    new TransferResponse(

                                            request.stops()
                                                    .get(index)
                                                    .reference(),

                                            request.stops()
                                                    .get(index + 1)
                                                    .reference(),

                                            request.transferEstimates()
                                                    .get(index)
                                                    .map(TravelEstimateResponse::from)
                                                    .orElse(null)
                                    )
                            )
                            .toList();

            return new SequenceResponse(

                    assessment.sequence(),

                    ShipmentGeographicDiscoveryResponse
                            .SequenceResponse.from(
                                    assessment.geographicEvaluation()
                            ),

                    temporal.status(),

                    temporal.scheduleAssessment()
                            .map(schedule -> ScheduleResponse.from(
                                    schedule,
                                    request.stops()
                                            .stream()
                                            .map(stop -> stop.reference())
                                            .toList()
                            ))
                            .orElse(null),

                    stops,

                    transfers,

                    temporal.missingHandlingEstimates(),

                    temporal.undeterminedHandlingActivities(),

                    temporal.missingTransferEstimates()
            );
        }
    }

    // ========================================================
    // Schedule results
    // ========================================================

    public record ScheduleResponse(

            DurationRangeResponse elapsedDuration,

            DurationRangeResponse maximumLateness,

            ScheduleScenarioResponse minimumDurationScenario,

            ScheduleScenarioResponse maximumDurationScenario

    ) {

        public static ScheduleResponse from(

                TemporalScheduleRangeAssessment assessment,

                List<String> stopReferences

        ) {

            return new ScheduleResponse(

                    DurationRangeResponse.from(
                            assessment.elapsedDurationRange()
                    ),

                    DurationRangeResponse.from(
                            assessment.maximumLatenessRange()
                    ),

                    ScheduleScenarioResponse.from(

                            assessment.minimumAssessment(),

                            stopReferences
                    ),

                    ScheduleScenarioResponse.from(

                            assessment.maximumAssessment(),

                            stopReferences
                    )
            );
        }
    }

    public record ScheduleScenarioResponse(

            Instant initialArrivalAt,

            Instant finalCompletionAt,

            TemporalScheduleAssessment.Status status,

            long violatedStopCount,

            BigDecimal elapsedSeconds,

            BigDecimal travelSeconds,

            BigDecimal handlingSeconds,

            BigDecimal waitingSeconds,

            List<ScheduleStopResponse> stops

    ) {

        public static ScheduleScenarioResponse from(

                TemporalScheduleAssessment assessment,

                List<String> stopReferences

        ) {

            var assessments =
                    assessment.stopAssessments();

            if (assessments.size() != stopReferences.size()) {

                throw new IllegalStateException(
                        "Schedule stops do not match planning stops"
                );
            }

            return new ScheduleScenarioResponse(

                    assessment.initialArrivalAt(),

                    assessment.finalCompletionAt(),

                    assessment.status(),

                    assessment.violatedStopCount(),

                    DurationRangeResponse.seconds(
                            assessment.totalElapsedDuration()
                    ),

                    DurationRangeResponse.seconds(
                            assessment.totalTransferDuration()
                    ),

                    DurationRangeResponse.seconds(
                            assessment.totalServiceDuration()
                    ),

                    DurationRangeResponse.seconds(
                            assessment.totalWaitingDuration()
                    ),

                    IntStream.range(0, assessments.size())
                            .mapToObj(index -> {

                                var stop =
                                        assessments.get(index);

                                return new ScheduleStopResponse(

                                        stopReferences.get(index),

                                        stop.arrivalAt(),

                                        stop.serviceStartAt(),

                                        stop.serviceCompletionAt(),

                                        DurationRangeResponse.seconds(
                                                stop.waitingDuration()
                                        ),

                                        DurationRangeResponse.seconds(
                                                stop.serviceDuration()
                                        ),

                                        DurationRangeResponse.seconds(
                                                stop.latenessDuration()
                                        ),

                                        stop.satisfiesServiceWindow()
                                );
                            })
                            .toList()
            );
        }
    }

    public record ScheduleStopResponse(

            String stopReference,

            Instant arrivalAt,

            Instant serviceStartAt,

            Instant serviceCompletionAt,

            BigDecimal waitingSeconds,

            BigDecimal handlingSeconds,

            BigDecimal latenessSeconds,

            boolean satisfiesServiceWindow

    ) {
    }


    // ========================================================
    // Stop handling estimates
    // ========================================================

    public record StopResponse(

            String stopReference,

            UUID shipmentId,

            UUID locationId,

            Set<Activity> requiredActivities,

            Set<Activity> undeterminedActivities,

            DurationRangeResponse knownHandlingDuration,

            List<HandlingActivityResponse> handlingActivities

    ) {
    }

    public record HandlingActivityResponse(

            Activity activity,

            DurationRangeResponse duration,

            HandlingDurationRangeEstimate.Source source,

            StopHandlingRangeEstimate.ResolutionLevel
            resolutionLevel,

            String basisReference

    ) {

        public static HandlingActivityResponse from(

                Activity activity,

                StopHandlingRangeEstimate.ResolvedActivity resolved

        ) {

            var estimate =
                    resolved.estimate();

            return new HandlingActivityResponse(

                    activity,

                    DurationRangeResponse.from(
                            estimate.durationRange()
                    ),

                    estimate.source(),

                    resolved.resolutionLevel(),

                    estimate.basisReference()
            );
        }
    }

    // ========================================================
    // Travel estimation evidence
    // ========================================================

    public record TransferResponse(

            String departureStopReference,

            String arrivalStopReference,

            TravelEstimateResponse estimate

    ) {
    }

    public record TravelEstimateResponse(

            DurationRangeResponse duration,

            TravelDurationEstimate.Source source,

            String basisReference

    ) {

        public static TravelEstimateResponse from(
                TravelDurationRangeEstimate estimate
        ) {

            return new TravelEstimateResponse(

                    DurationRangeResponse.from(
                            estimate.durationRange()
                    ),

                    estimate.source(),

                    estimate.basisReference()
            );
        }
    }

    // ========================================================
    // Precise canonical duration representation
    // ========================================================

    public record DurationRangeResponse(

            BigDecimal minimumSeconds,

            BigDecimal maximumSeconds

    ) {

        public static DurationRangeResponse from(
                DurationRange range
        ) {

            return new DurationRangeResponse(

                    seconds(range.minimum()),

                    seconds(range.maximum())
            );
        }

        private static BigDecimal seconds(
                Duration duration
        ) {

            return BigDecimal.valueOf(
                            duration.getSeconds()
                    )
                    .add(
                            BigDecimal.valueOf(
                                    duration.getNano(),
                                    9
                            )
                    )
                    .stripTrailingZeros();
        }
    }
}