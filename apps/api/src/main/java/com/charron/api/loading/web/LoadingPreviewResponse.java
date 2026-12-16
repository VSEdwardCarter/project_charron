
package com.charron.api.loading.web;

import com.charron.api.loading.domain.LoadWeightFeasibility;

import java.util.List;
import java.util.UUID;

public record LoadingPreviewResponse(
        UUID cargoSpaceId,
        String status,
        String reason,
        List<CargoPlacementResponse> placements,
        String spatialStatus,
        PayloadFeasibilityResponse payloadFeasibility
) {

    public LoadingPreviewResponse(
            UUID cargoSpaceId,
            String status,
            String reason,
            List<CargoPlacementResponse> placements
    ) {

        this(
                cargoSpaceId,
                status,
                reason,
                placements,
                status,
                null
        );
    }

    public record PayloadFeasibilityResponse(
            String status,
            String knownWeightGrams,
            String totalWeightGrams,
            long unknownWeightLines,
            Long availablePayloadGrams,
            Long remainingPayloadGrams,
            String reason,
            String capacityBasis
    ) {

        public static PayloadFeasibilityResponse from(
                LoadWeightFeasibility.AggregateResult result
        ) {

            return new PayloadFeasibilityResponse(
                    result.status().name(),

                    result.knownWeightGrams().toString(),

                    result.totalWeightGrams() == null
                            ? null
                            : result.totalWeightGrams().toString(),

                    result.unknownWeightLines(),

                    result.availablePayload() == null
                            ? null
                            : result.availablePayload().grams(),

                    result.remainingPayload() == null
                            ? null
                            : result.remainingPayload().grams(),

                    result.reason(),

                    "BASELINE_EQUIPMENT"
            );
        }
    }

    public record CargoPlacementResponse(
            UUID loadCargoLineId,
            UUID cargoId,
            UUID cargoSpaceId,
            long unitIndex,
            long xMm,
            long yMm,
            long zMm,
            String orientation,
            long lengthMm,
            long widthMm,
            long heightMm,
            String label
    ) {
    }
}
