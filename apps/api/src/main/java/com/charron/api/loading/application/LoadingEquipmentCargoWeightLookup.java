package com.charron.api.loading.application;

import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

public interface LoadingEquipmentCargoWeightLookup {

    CargoWeightSummary summarize(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId
    );

    record CargoWeightSummary(
            long assignedCargoLines,
            long unknownWeightLines,
            BigInteger knownWeightGrams
    ) {

        public CargoWeightSummary {

            Objects.requireNonNull(
                    knownWeightGrams,
                    "Known cargo weight is required"
            );

            if (assignedCargoLines < 0) {
                throw new IllegalArgumentException(
                        "Assigned cargo line count cannot be negative"
                );
            }

            if (unknownWeightLines < 0
                    || unknownWeightLines > assignedCargoLines) {

                throw new IllegalArgumentException(
                        "Invalid unknown cargo weight line count"
                );
            }

            if (knownWeightGrams.signum() < 0) {

                throw new IllegalArgumentException(
                        "Known cargo weight cannot be negative"
                );
            }
        }

        public boolean hasCompleteWeight() {

            return unknownWeightLines == 0;
        }

        public boolean hasAssignedCargo() {

            return assignedCargoLines > 0;
        }
    }
}