package com.charron.api.planning.application;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoHandlingConstraints;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.cargo.domain.CargoPackaging;

import com.charron.api.common.measurement.Dimensions;
import com.charron.api.common.measurement.Weight;

import com.charron.api.fleet.application.EquipmentCargoSpaceRepository;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentWeightResolver;

import com.charron.api.handling.application.HandlingProfileRepository;
import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.loading.application.LoadingCargoCatalogLookup;
import com.charron.api.loading.domain.MixedCargoPlacementGenerator;
import com.charron.api.loading.domain.PlacementComputationBudget;

import com.charron.api.planning.domain.PreliminaryTransportationScenario;
import com.charron.api.planning.domain.ShipmentSequenceEquipmentAssessment;
import com.charron.api.planning.domain.ShipmentTransportationOpportunityAssessment;

import com.charron.api.shipment.application.GeographicCompatibilityPolicyService;
import com.charron.api.shipment.application.ShipmentGeographicRepository;
import com.charron.api.shipment.application.ShipmentRepository;

import com.charron.api.shipment.domain.GeographicCompatibilityPolicySnapshot;
import com.charron.api.shipment.domain.PendingShipmentGeographicSnapshot;
import com.charron.api.shipment.domain.Shipment;
import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;
import com.charron.api.shipment.domain.ShipmentStatus;

import com.charron.api.travel.application.TravelEstimationPolicyRepository;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class TransportationEquipmentAssessmentService {

    // ========================================================
    // Equipment assessment request
    // ========================================================

    public record Request(

            UUID referenceShipmentId,

            long expectedReferenceDemandRevision,

            UUID candidateShipmentId,

            long expectedCandidateDemandRevision,

            ShipmentGeographicSequence sequence,

            Instant initialArrivalAt,

            UUID equipmentId,

            UUID cargoSpaceId

    ) {

        public Request {

            Objects.requireNonNull(referenceShipmentId);

            Objects.requireNonNull(candidateShipmentId);

            Objects.requireNonNull(sequence);

            Objects.requireNonNull(initialArrivalAt);

            Objects.requireNonNull(equipmentId);

            Objects.requireNonNull(cargoSpaceId);

            if (referenceShipmentId.equals(
                    candidateShipmentId
            )) {

                throw new IllegalArgumentException(
                        "Transportation assessment requires "
                                + "distinct shipments"
                );
            }

            if (expectedReferenceDemandRevision < 0

                    || expectedCandidateDemandRevision < 0) {

                throw new IllegalArgumentException(
                        "Expected shipment demand revisions "
                                + "cannot be negative"
                );
            }
        }
    }

    // ========================================================
    // Application assessment result
    // ========================================================

    public record Result(

            ShipmentSequenceEquipmentAssessment assessment,

            String equipmentName,

            String cargoSpaceName,

            GeographicCompatibilityPolicySnapshot geographicPolicy,

            TravelEstimationPolicySnapshot travelPolicy,

            HandlingProfileSnapshot organizationHandlingProfile,

            Map<UUID, HandlingProfileSnapshot>
            locationHandlingProfiles

    ) {

        public Result {

            Objects.requireNonNull(assessment);

            Objects.requireNonNull(equipmentName);

            Objects.requireNonNull(cargoSpaceName);

            Objects.requireNonNull(geographicPolicy);

            Objects.requireNonNull(travelPolicy);

            Objects.requireNonNull(organizationHandlingProfile);

            locationHandlingProfiles =
                    Map.copyOf(locationHandlingProfiles);
        }
    }

    // ========================================================
    // Dependencies
    // ========================================================

    private final ShipmentGeographicRepository
            geographicRepository;

    private final ShipmentRepository shipmentRepository;

    private final GeographicCompatibilityPolicyService
            geographicPolicyService;

    private final EquipmentRepository equipmentRepository;

    private final EquipmentCargoSpaceRepository
            cargoSpaceRepository;

    private final LoadingCargoCatalogLookup cargoCatalogLookup;

    private final HandlingProfileRepository handlingRepository;

    private final TravelEstimationPolicyRepository
            travelRepository;

    private final int maxModeledUnits;

    private final long maxComputationWork;

    public TransportationEquipmentAssessmentService(

            ShipmentGeographicRepository geographicRepository,

            ShipmentRepository shipmentRepository,

            GeographicCompatibilityPolicyService
                    geographicPolicyService,

            EquipmentRepository equipmentRepository,

            EquipmentCargoSpaceRepository cargoSpaceRepository,

            LoadingCargoCatalogLookup cargoCatalogLookup,

            HandlingProfileRepository handlingRepository,

            TravelEstimationPolicyRepository travelRepository,

            @Value("${charron.loading.max-modeled-units:1000}")
            int maxModeledUnits,

            @Value("${charron.loading.max-computation-work:500000000}")
            long maxComputationWork

    ) {

        this.geographicRepository =
                Objects.requireNonNull(geographicRepository);

        this.shipmentRepository =
                Objects.requireNonNull(shipmentRepository);

        this.geographicPolicyService =
                Objects.requireNonNull(geographicPolicyService);

        this.equipmentRepository =
                Objects.requireNonNull(equipmentRepository);

        this.cargoSpaceRepository =
                Objects.requireNonNull(cargoSpaceRepository);

        this.cargoCatalogLookup =
                Objects.requireNonNull(cargoCatalogLookup);

        this.handlingRepository =
                Objects.requireNonNull(handlingRepository);

        this.travelRepository =
                Objects.requireNonNull(travelRepository);

        if (maxModeledUnits <= 0) {

            throw new IllegalArgumentException(
                    "Maximum modeled units must be positive"
            );
        }

        if (maxComputationWork <= 0) {

            throw new IllegalArgumentException(
                    "Maximum computational work must be positive"
            );
        }

        this.maxModeledUnits = maxModeledUnits;

        this.maxComputationWork = maxComputationWork;
    }

    // ========================================================
    // Read-only on-demand assessment
    // ========================================================

    @Transactional(

            readOnly = true,

            isolation = Isolation.READ_COMMITTED

    )
    public Result assess(

            UUID organizationId,

            Request request

    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(request);

        // ====================================================
        // Resolve selected pending shipments
        // ====================================================

        var firstSnapshot = resolveGeographicSnapshot(

                organizationId,

                request.referenceShipmentId(),

                request.expectedReferenceDemandRevision()
        );

        var secondSnapshot = resolveGeographicSnapshot(

                organizationId,

                request.candidateShipmentId(),

                request.expectedCandidateDemandRevision()
        );

        Shipment first = resolveShipment(

                organizationId,

                firstSnapshot
        );

        Shipment second = resolveShipment(

                organizationId,

                secondSnapshot
        );

        // ====================================================
        // Resolve equipment and selected cargo space
        // ====================================================

        Equipment equipment = resolveEquipment(

                organizationId,

                request.equipmentId()
        );

        var cargoSpace = cargoSpaceRepository.findById(

                organizationId,

                request.cargoSpaceId()

        ).orElseThrow(() ->

                new NoSuchElementException(
                        "Selected cargo space was not found"
                )
        );

        if (

                !request.cargoSpaceId().equals(
                        cargoSpace.id()
                )

                        || !equipment.getId().equals(
                        cargoSpace.equipmentId()
                )

        ) {

            throw new NoSuchElementException(
                    "Selected cargo space was not found "
                            + "for the requested equipment"
            );
        }

        var equipmentScenario =

                new ShipmentSequenceEquipmentAssessment
                        .EquipmentScenario(

                        organizationId,

                        equipment.getId(),

                        cargoSpace.id(),

                        resolveBaselinePayload(
                                equipment
                        ),

                        cargoSpace.specifications()
                );

        // ====================================================
        // Resolve cargo catalog definitions
        // ====================================================

        Map<UUID, Cargo> catalog = resolveCargoCatalog(

                organizationId,

                first,

                second
        );

        // ====================================================
        // Capture applicable planning policies
        // ====================================================

        var geographicPolicy =
                geographicPolicyService.get(
                        organizationId
                );

        if (!organizationId.equals(
                geographicPolicy.policy().organizationId()
        )) {

            throw new IllegalStateException(
                    "Geographic policy organization mismatch"
            );
        }

        var travelPolicy =
                travelRepository.findByOrganizationId(

                        organizationId

                ).orElseGet(() ->

                        TravelEstimationPolicySnapshot
                                .unconfigured(organizationId)
                );

        if (!organizationId.equals(
                travelPolicy.policy().organizationId()
        )) {

            throw new IllegalStateException(
                    "Travel policy organization mismatch"
            );
        }

        var organizationHandling =
                handlingRepository.findByScope(

                        organizationId,

                        Optional.empty()

                ).orElseGet(() ->

                        HandlingProfileSnapshot.unconfigured(

                                organizationId,

                                Optional.empty()
                        )
                );

        validateHandlingScope(

                organizationHandling,

                organizationId,

                Optional.empty()
        );

        Set<UUID> locationIds = new HashSet<>();

        locationIds.add(first.originLocationId());

        locationIds.add(first.destinationLocationId());

        locationIds.add(second.originLocationId());

        locationIds.add(second.destinationLocationId());

        Map<UUID, HandlingProfileSnapshot> locationProfiles =
                handlingRepository.findLocationProfiles(

                        organizationId,

                        locationIds
                );

        Map<UUID, HandlingDurationProfile> locationEstimates =
                new HashMap<>();

        locationProfiles.forEach((locationId, snapshot) -> {

            if (!locationIds.contains(locationId)) {

                throw new IllegalStateException(
                        "Unexpected location handling profile"
                );
            }

            validateHandlingScope(

                    snapshot,

                    organizationId,

                    Optional.of(locationId)
            );

            locationEstimates.put(

                    locationId,

                    snapshot.toHandlingDurationProfile()
            );
        });

        var organizationEstimates =
                organizationHandling.toHandlingDurationProfile();

        var travelModel = Optional.of(
                travelPolicy.effectiveModel()
        );

        // ====================================================
        // Reconstruct the current preliminary assessment
        // ====================================================

        var geographicCandidate =

                new ShipmentGeographicCandidateAssessment(

                        firstSnapshot,

                        secondSnapshot,

                        geographicPolicy
                );

        var preliminary =
                ShipmentTransportationOpportunityAssessment
                        .evaluate(

                                geographicCandidate,

                                organizationEstimates,

                                locationEstimates,

                                travelModel,

                                PreliminaryTransportationScenario
                                        .inputsFor(

                                                geographicCandidate,

                                                request.initialArrivalAt()
                                        )
                        );

        // ====================================================
        // Evaluate only the requested equipment and sequence
        // ====================================================

        var assessment =
                ShipmentSequenceEquipmentAssessment.assess(

                        preliminary.assessmentFor(
                                request.sequence()
                        ),

                        first,

                        second,

                        catalog,

                        equipmentScenario,

                        organizationEstimates,

                        locationEstimates,

                        travelModel,

                        maxModeledUnits,

                        PlacementComputationBudget.limited(
                                maxComputationWork
                        )
                );

        return new Result(

                assessment,

                equipment.getName(),

                cargoSpace.name(),

                geographicPolicy,

                travelPolicy,

                organizationHandling,

                locationProfiles
        );
    }

    // ========================================================
    // Shipment snapshot retrieval
    // ========================================================

    private PendingShipmentGeographicSnapshot
    resolveGeographicSnapshot(

            UUID organizationId,

            UUID shipmentId,

            long expectedDemandRevision

    ) {

        var snapshot =
                geographicRepository.findPendingById(

                        organizationId,

                        shipmentId

                ).orElseThrow(() ->

                        new NoSuchElementException(
                                "Selected pending shipment was not found"
                        )
                );

        if (

                !organizationId.equals(
                        snapshot.organizationId()
                )

                        || !shipmentId.equals(
                        snapshot.shipmentId()
                )

        ) {

            throw new IllegalStateException(
                    "Shipment geographic snapshot identity mismatch"
            );
        }

        if (snapshot.demandRevision() !=
                expectedDemandRevision) {

            throw demandChanged();
        }

        return snapshot;
    }

    private Shipment resolveShipment(

            UUID organizationId,

            PendingShipmentGeographicSnapshot snapshot

    ) {

        Shipment shipment =
                shipmentRepository.findById(

                        organizationId,

                        snapshot.shipmentId()

                ).orElseThrow(() ->

                        new NoSuchElementException(
                                "Selected shipment was not found"
                        )
                );

        if (

                !organizationId.equals(
                        shipment.organizationId()
                )

                        || !snapshot.shipmentId().equals(
                        shipment.id()
                )

        ) {

            throw new IllegalStateException(
                    "Shipment identity mismatch"
            );
        }

        if (

                shipment.status() != ShipmentStatus.PENDING

                        || shipment.demandRevision() !=
                        snapshot.demandRevision()

                        || !shipment.reference().equals(
                        snapshot.reference()
                )

                        || !shipment.originLocationId().equals(
                        snapshot.origin().locationId()
                )

                        || !shipment.destinationLocationId().equals(
                        snapshot.destination().locationId()
                )

                        || !shipment.availableForPickupAt().equals(
                        snapshot.availableForPickupAt()
                )

                        || !shipment.deliveryWindowStart().equals(
                        snapshot.deliveryWindowStart()
                )

                        || !shipment.deliveryWindowEnd().equals(
                        snapshot.deliveryWindowEnd()
                )

        ) {

            throw demandChanged();
        }

        return shipment;
    }

    private static OptimisticLockingFailureException
    demandChanged() {

        return new OptimisticLockingFailureException(

                "Shipment demand has changed. Refresh the "
                        + "transportation opportunity before "
                        + "requesting an equipment assessment."
        );
    }

    // ========================================================
    // Equipment resolution
    // ========================================================

    private Equipment resolveEquipment(

            UUID organizationId,

            UUID equipmentId

    ) {

        Equipment equipment =
                equipmentRepository.findIdentityById(

                        organizationId,

                        equipmentId

                ).orElseThrow(() ->

                        new NoSuchElementException(
                                "Selected equipment was not found"
                        )
                );

        if (!equipmentId.equals(equipment.getId())) {

            throw new IllegalStateException(
                    "Equipment identity mismatch"
            );
        }

        equipmentRepository
                .findSpecificationsByEquipmentId(

                        organizationId,

                        equipmentId
                )

                .ifPresent(
                        equipment::updateSpecifications
                );

        return equipment;
    }

    private static Weight resolveBaselinePayload(
            Equipment equipment
    ) {

        var specifications =
                equipment.getSpecifications();

        var weights = specifications == null

                ? null

                : specifications.weightSpecifications();

        if (

                weights == null

                        || weights.emptyWeight() == null

                        || (

                        weights.grossWeightRating() == null

                                && weights.ratedPayloadCapacity() == null
                )

        ) {

            return null;
        }

        return EquipmentWeightResolver.resolveAvailablePayload(

                equipment,

                null
        );
    }

    // ========================================================
    // Cargo catalog resolution
    // ========================================================

    private Map<UUID, Cargo> resolveCargoCatalog(

            UUID organizationId,

            Shipment first,

            Shipment second

    ) {

        Set<UUID> cargoIds = new HashSet<>();

        first.cargo().forEach(line ->

                cargoIds.add(line.cargoId())
        );

        second.cargo().forEach(line ->

                cargoIds.add(line.cargoId())
        );

        Map<UUID, Cargo> catalog =
                new HashMap<>();

        for (UUID cargoId : cargoIds) {

            cargoCatalogLookup.findById(

                    organizationId,

                    cargoId

            ).ifPresent(details -> {

                if (!cargoId.equals(details.id())) {

                    throw new IllegalStateException(
                            "Cargo catalog identity mismatch"
                    );
                }

                catalog.put(

                        cargoId,

                        toDomainCargo(details)
                );
            });
        }

        return Map.copyOf(catalog);
    }

    private static Cargo toDomainCargo(

            LoadingCargoCatalogLookup.CargoDetails details

    ) {

        Cargo cargo = new Cargo(

                details.id(),

                details.name(),

                null,

                null
        );

        Weight weight = details.weightGrams() == null

                ? null

                : new Weight(details.weightGrams());

        Dimensions dimensions = null;

        if (

                details.lengthMm() != null

                        && details.widthMm() != null

                        && details.heightMm() != null

        ) {

            dimensions = new Dimensions(

                    details.lengthMm(),

                    details.widthMm(),

                    details.heightMm()
            );
        }

        if (weight != null || dimensions != null) {

            cargo.setMeasurements(

                    new CargoMeasurements(

                            weight,

                            dimensions
                    )
            );
        }

        cargo.setPackaging(

                new CargoPackaging(

                        details.packagingType(),

                        details.packagingEnclosed(),

                        details.packagingPalletized()
                )
        );

        cargo.setHandlingConstraints(

                new CargoHandlingConstraints(

                        details.stackable(),

                        details.maxSupportedWeightGrams() == null

                                ? null

                                : new Weight(
                                details.maxSupportedWeightGrams()
                        ),

                        details.floorPlacementRequired(),

                        details.orientationPolicy()
                )
        );

        return cargo;
    }

    // ========================================================
    // Handling policy ownership validation
    // ========================================================

    private static void validateHandlingScope(

            HandlingProfileSnapshot snapshot,

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        Objects.requireNonNull(snapshot);

        if (

                !organizationId.equals(

                        snapshot.configuration()
                                .organizationId()
                )

                        || !locationId.equals(

                        snapshot.configuration()
                                .locationId()
                )

        ) {

            throw new IllegalStateException(
                    "Handling profile does not match "
                            + "the requested organization or location"
            );
        }
    }
}