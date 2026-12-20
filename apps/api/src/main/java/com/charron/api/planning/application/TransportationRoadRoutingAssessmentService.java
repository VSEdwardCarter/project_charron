package com.charron.api.planning.application;

import com.charron.api.planning.domain
        .ShipmentSequenceRoadTemporalAssessment;

import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.TruckRoutingProfile;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import org.springframework.transaction.support
        .TransactionSynchronizationManager;

import java.util.Objects;
import java.util.UUID;

@Service
public class TransportationRoadRoutingAssessmentService {

    // ========================================================
    // Selected road routing scenario
    //
    // The baseline vehicle profile is separate from the
    // selected equipment's available payload capacity.
    //
    // It describes the complete hypothetical operating
    // vehicle configuration before adding planned cargo.
    // ========================================================

    public record Request(

            TransportationEquipmentAssessmentService.Request
            equipmentRequest,

            TruckRoutingProfile baselineProfile

    ) {

        public Request {

            Objects.requireNonNull(
                    equipmentRequest
            );

            Objects.requireNonNull(
                    baselineProfile
            );
        }
    }

    // ========================================================
    // Combined application assessment
    // ========================================================

    public record Result(

            TransportationEquipmentAssessmentService.Result
            equipmentAssessment,

            TruckRoutingProfile baselineProfile,

            ShipmentSequenceRoadTemporalAssessment
            roadTemporalAssessment

    ) {

        public Result {

            Objects.requireNonNull(equipmentAssessment);

            Objects.requireNonNull(baselineProfile);

            Objects.requireNonNull(roadTemporalAssessment);

            if (!equipmentAssessment.assessment()

                    .sequence()

                    .equals(
                            roadTemporalAssessment.sequence()
                    )) {

                throw new IllegalArgumentException(
                        "Equipment and road temporal assessments "
                                + "must describe the same sequence"
                );
            }
        }
    }

    // ========================================================
    // Routing availability
    // ========================================================

    public static final class RoutingUnavailableException
            extends RuntimeException {

        public RoutingUnavailableException() {

            super(
                    "Road routing is not configured"
            );
        }
    }

    // ========================================================
    // Dependencies
    // ========================================================

    private final TransportationEquipmentAssessmentService
            equipmentAssessmentService;

    private final ObjectProvider<RoadRoutingProvider>
            routingProviders;

    public TransportationRoadRoutingAssessmentService(

            TransportationEquipmentAssessmentService
                    equipmentAssessmentService,

            ObjectProvider<RoadRoutingProvider>
                    routingProviders

    ) {

        this.equipmentAssessmentService =
                Objects.requireNonNull(
                        equipmentAssessmentService
                );

        this.routingProviders =
                Objects.requireNonNull(
                        routingProviders
                );
    }

    // ========================================================
    // On-demand road routing assessment
    //
    // Do not execute this orchestration inside a database
    // transaction. Equipment assessment establishes its own
    // read-only transaction through the existing service.
    // ========================================================

    public Result assess(

            UUID organizationId,

            Request request

    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(request);

        requireNoActiveTransaction();

        RoadRoutingProvider provider =
                routingProviders.getIfAvailable();

        if (provider == null) {

            throw new RoutingUnavailableException();
        }

        // ====================================================
        // Retrieve and validate equipment assessment evidence.
        // ====================================================

        var equipmentResult = equipmentAssessmentService.assess(

                organizationId,

                request.equipmentRequest()
        );

        var equipmentAssessment =
                equipmentResult.assessment();

        // The equipment assessment transaction must have
        // completed before issuing network-based requests.

        requireNoActiveTransaction();

        if (!organizationId.equals(

                equipmentAssessment.sequence().organizationId()

        )) {

            throw new IllegalStateException(
                    "Equipment assessment organization mismatch"
            );
        }

        // ====================================================
        // Calculate equipment-specific road routes.
        // ====================================================

        var routingService =
                new ShipmentSequenceRoadRoutingService(
                        provider
                );

        var routingAssessment = routingService.assess(

                equipmentAssessment.payloadAssessment(),

                request.baselineProfile()
        );

        // ====================================================
        // Refine the established equipment temporal assessment.
        // ====================================================

        var roadTemporalAssessment =

                ShipmentSequenceRoadTemporalAssessment.evaluate(

                        equipmentAssessment

                                .equipmentTemporalAssessment()

                                .planningAssessment(),

                        routingAssessment
                );

        return new Result(

                equipmentResult,

                request.baselineProfile(),

                roadTemporalAssessment
        );
    }

    // ========================================================
    // Transaction boundary protection
    // ========================================================

    private static void requireNoActiveTransaction() {

        if (TransactionSynchronizationManager
                .isActualTransactionActive()) {

            throw new IllegalStateException(
                    "Road routing assessment cannot execute "
                            + "inside an active database transaction"
            );
        }
    }
}