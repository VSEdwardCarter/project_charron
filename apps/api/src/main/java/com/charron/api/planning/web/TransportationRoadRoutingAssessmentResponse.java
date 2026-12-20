package com.charron.api.planning.web;

import com.charron.api.common.measurement.DurationRange;

import com.charron.api.planning.application
        .TransportationRoadRoutingAssessmentService;

import com.charron.api.planning.domain
        .ShipmentPlanningSequence.Action;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.Attempted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRouted;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.NotRoutedReason;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadRoutingAssessment.TransferAssessment;

import com.charron.api.routing.domain.RoadRouteGeometry;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoutingProvenance;
import com.charron.api.routing.domain.TruckRoutingProfile;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record TransportationRoadRoutingAssessmentResponse(

        TransportationEquipmentAssessmentResponse
        equipmentAssessment,

        RoadRoutingResponse roadRoutingAssessment,

        TransportationOpportunityAssessmentResponse
                .SequenceResponse roadTemporalAssessment

) {

    // ========================================================
    // Combined application response
    // ========================================================

    public static TransportationRoadRoutingAssessmentResponse from(

            TransportationRoadRoutingAssessmentService.Result result

    ) {

        Objects.requireNonNull(result);

        var roadTemporal =
                result.roadTemporalAssessment();

        var equipmentTemporal =
                result.equipmentAssessment()

                        .assessment()

                        .equipmentTemporalAssessment();

        return new TransportationRoadRoutingAssessmentResponse(

                TransportationEquipmentAssessmentResponse.from(
                        result.equipmentAssessment()
                ),

                new RoadRoutingResponse(

                        VehicleProfileResponse.from(
                                result.baselineProfile()
                        ),

                        roadTemporal.routingAssessment()

                                .transfers()

                                .stream()

                                .map(TransferResponse::from)

                                .toList()
                ),

                TransportationOpportunityAssessmentResponse

                        .SequenceResponse.from(

                                equipmentTemporal,

                                roadTemporal
                        )
        );
    }

    // ========================================================
    // Routing evidence
    // ========================================================

    public enum TransferStatus {

        SUCCESS,

        FAILURE,

        NOT_ROUTED
    }

    public record RoadRoutingResponse(

            VehicleProfileResponse baselineProfile,

            List<TransferResponse> transfers

    ) {

        public RoadRoutingResponse {

            transfers = List.copyOf(transfers);
        }
    }

    // ========================================================
    // Vehicle characteristics
    // ========================================================

    public record VehicleProfileResponse(

            String grossOperatingWeightGrams,

            Long overallLengthMillimeters,

            Long overallWidthMillimeters,

            Long overallHeightMillimeters,

            Integer axleCount,

            boolean completeCharacteristics

    ) {

        public static VehicleProfileResponse from(
                TruckRoutingProfile profile
        ) {

            return new VehicleProfileResponse(

                    profile.grossOperatingWeight() == null

                            ? null

                            : Long.toString(

                            profile.grossOperatingWeight()
                                    .grams()
                    ),

                    profile.overallLengthMillimeters(),

                    profile.overallWidthMillimeters(),

                    profile.overallHeightMillimeters(),

                    profile.axleCount(),

                    profile.hasCompleteCharacteristics()
            );
        }
    }

    // ========================================================
    // Routing provenance
    // ========================================================

    public record ProvenanceResponse(

            String provider,

            String providerVersion,

            String datasetReference,

            Instant calculatedAt

    ) {

        public static ProvenanceResponse from(
                RoutingProvenance provenance
        ) {

            return new ProvenanceResponse(

                    provenance.provider(),

                    provenance.providerVersion().orElse(null),

                    provenance.datasetReference().orElse(null),

                    provenance.calculatedAt()
            );
        }
    }

    // ========================================================
    // Transfer-specific routing response
    // ========================================================

    public record TransferResponse(

            Action departureAction,

            Action arrivalAction,

            UUID departureLocationId,

            UUID arrivalLocationId,

            List<UUID> plannedShipmentsAboard,

            TransferStatus status,

            VehicleProfileResponse vehicleProfile,

            Long distanceMeters,

            BigDecimal travelDurationSeconds,

            GeoJsonFeature feature,

            ProvenanceResponse provenance,

            List<RoadRoutingOutcome.Limitation> limitations,

            RoadRoutingOutcome.FailureReason failureReason,

            NotRoutedReason notRoutedReason

    ) {

        public TransferResponse {

            plannedShipmentsAboard =
                    List.copyOf(plannedShipmentsAboard);

            limitations =
                    List.copyOf(limitations);
        }

        public static TransferResponse from(
                TransferAssessment assessment
        ) {

            Objects.requireNonNull(assessment);

            var transfer = assessment.transfer();

            var departureAction =
                    transfer.departure().action();

            var arrivalAction =
                    transfer.arrival().action();

            var departureLocationId =
                    transfer.departure().locationId();

            var arrivalLocationId =
                    transfer.arrival().locationId();

            var plannedShipments = transfer

                    .plannedShipmentsAboard()

                    .stream()

                    .sorted()

                    .toList();

            if (assessment instanceof NotRouted skipped) {

                return new TransferResponse(

                        departureAction,

                        arrivalAction,

                        departureLocationId,

                        arrivalLocationId,

                        plannedShipments,

                        TransferStatus.NOT_ROUTED,

                        skipped.resolvedProfile()

                                .map(VehicleProfileResponse::from)

                                .orElse(null),

                        null,

                        null,

                        null,

                        null,

                        List.of(),

                        null,

                        skipped.reason()
                );
            }

            var outcome =
                    ((Attempted) assessment).outcome();

            var profile = VehicleProfileResponse.from(

                    outcome.request().vehicleProfile()
            );

            var provenance = ProvenanceResponse.from(

                    outcome.provenance()
            );

            if (outcome instanceof RoadRoutingOutcome.Failure failure) {

                return new TransferResponse(

                        departureAction,

                        arrivalAction,

                        departureLocationId,

                        arrivalLocationId,

                        plannedShipments,

                        TransferStatus.FAILURE,

                        profile,

                        null,

                        null,

                        null,

                        provenance,

                        List.of(),

                        failure.reason(),

                        null
                );
            }

            var success =
                    (RoadRoutingOutcome.Success) outcome;

            BigDecimal durationSeconds =

                    TransportationOpportunityAssessmentResponse

                            .DurationRangeResponse.from(

                                    DurationRange.exact(
                                            success.travelDuration()
                                    )
                            )

                            .minimumSeconds();

            var feature = GeoJsonFeature.from(

                    success.legs().getFirst().geometry(),

                    new GeoJsonProperties(

                            departureAction,

                            arrivalAction,

                            profile.grossOperatingWeightGrams(),

                            success.distanceMeters(),

                            durationSeconds
                    )
            );

            return new TransferResponse(

                    departureAction,

                    arrivalAction,

                    departureLocationId,

                    arrivalLocationId,

                    plannedShipments,

                    TransferStatus.SUCCESS,

                    profile,

                    success.distanceMeters(),

                    durationSeconds,

                    feature,

                    provenance,

                    success.limitations()

                            .stream()

                            .sorted()

                            .toList(),

                    null,

                    null
            );
        }
    }

    // ========================================================
    // GeoJSON serialization
    //
    // GeographicCoordinates stores latitude and longitude.
    // GeoJSON serializes longitude before latitude.
    // ========================================================

    public record GeoJsonFeature(

            String type,

            GeoJsonLineString geometry,

            GeoJsonProperties properties

    ) {

        public static GeoJsonFeature from(

                RoadRouteGeometry geometry,

                GeoJsonProperties properties

        ) {

            return new GeoJsonFeature(

                    "Feature",

                    GeoJsonLineString.from(geometry),

                    properties
            );
        }
    }

    public record GeoJsonLineString(

            String type,

            List<List<Double>> coordinates

    ) {

        public GeoJsonLineString {

            coordinates = coordinates.stream()

                    .map(List::copyOf)

                    .toList();
        }

        public static GeoJsonLineString from(
                RoadRouteGeometry geometry
        ) {

            return new GeoJsonLineString(

                    "LineString",

                    geometry.coordinates()

                            .stream()

                            .map(coordinate -> List.of(

                                    coordinate.longitude(),

                                    coordinate.latitude()
                            ))

                            .toList()
            );
        }
    }

    public record GeoJsonProperties(

            Action departureAction,

            Action arrivalAction,

            String grossOperatingWeightGrams,

            long distanceMeters,

            BigDecimal travelDurationSeconds

    ) {
    }
}