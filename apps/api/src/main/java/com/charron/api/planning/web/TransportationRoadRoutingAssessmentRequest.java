package com.charron.api.planning.web;

import com.charron.api.common.measurement.Weight;

import com.charron.api.planning.application
        .TransportationEquipmentAssessmentService;

import com.charron.api.planning.application
        .TransportationRoadRoutingAssessmentService;

import com.charron.api.routing.domain.TruckRoutingProfile;

import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import java.time.Instant;
import java.util.UUID;

public record TransportationRoadRoutingAssessmentRequest(

        Long expectedReferenceDemandRevision,

        UUID candidateShipmentId,

        Long expectedCandidateDemandRevision,

        ShipmentGeographicSequence sequence,

        Instant initialArrivalAt,

        UUID equipmentId,

        UUID cargoSpaceId,

        BaselineProfile baselineProfile

) {

    // ========================================================
    // Operator-supplied operating vehicle characteristics
    // ========================================================

    public record BaselineProfile(

            Long grossOperatingWeightGrams,

            Long overallLengthMillimeters,

            Long overallWidthMillimeters,

            Long overallHeightMillimeters,

            Integer axleCount

    ) {

        public TruckRoutingProfile toDomain() {

            Weight grossWeight =

                    grossOperatingWeightGrams == null

                            ? null

                            : new Weight(
                            grossOperatingWeightGrams
                    );

            return new TruckRoutingProfile(

                    grossWeight,

                    overallLengthMillimeters,

                    overallWidthMillimeters,

                    overallHeightMillimeters,

                    axleCount
            );
        }
    }

    // ========================================================
    // Request conversion
    // ========================================================

    public TransportationRoadRoutingAssessmentService.Request
    toApplicationRequest(
            UUID referenceShipmentId
    ) {

        require(referenceShipmentId);

        require(expectedReferenceDemandRevision);

        require(candidateShipmentId);

        require(expectedCandidateDemandRevision);

        require(sequence);

        require(initialArrivalAt);

        require(equipmentId);

        require(cargoSpaceId);

        require(baselineProfile);

        var equipmentRequest =
                new TransportationEquipmentAssessmentService
                        .Request(

                        referenceShipmentId,

                        expectedReferenceDemandRevision,

                        candidateShipmentId,

                        expectedCandidateDemandRevision,

                        sequence,

                        initialArrivalAt,

                        equipmentId,

                        cargoSpaceId
                );

        return new TransportationRoadRoutingAssessmentService
                .Request(

                equipmentRequest,

                baselineProfile.toDomain()
        );
    }

    private static void require(Object value) {

        if (value == null) {

            throw new IllegalArgumentException(
                    "Required road routing assessment "
                            + "parameter is missing"
            );
        }
    }
}