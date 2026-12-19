package com.charron.api.planning.application;

import com.charron.api.handling.application.HandlingProfileRepository;

import com.charron.api.handling.domain.HandlingDurationProfile;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.planning.domain.PreliminaryTransportationScenario;
import com.charron.api.planning.domain.ShipmentTransportationOpportunityAssessment;

import com.charron.api.shipment.application.ShipmentGeographicDiscoveryService;

import com.charron.api.shipment.domain.GeographicCompatibilityEvaluation;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;
import com.charron.api.shipment.domain.ShipmentGeographicOpportunity;
import com.charron.api.shipment.domain.ShipmentGeographicSequence;

import com.charron.api.travel.application.TravelEstimationPolicyRepository;
import com.charron.api.travel.domain.TravelEstimationPolicySnapshot;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class TransportationOpportunityAssessmentService {

    public static final int DEFAULT_PAGE_SIZE = 25;

    public static final int MAX_PAGE_SIZE = 100;

    // ========================================================
    // Application result
    // ========================================================

    public record CandidateAssessment(

            ShipmentGeographicOpportunity geographicOpportunity,

            ShipmentTransportationOpportunityAssessment
            transportationAssessment

    ) {

        public CandidateAssessment {

            Objects.requireNonNull(geographicOpportunity);

            Objects.requireNonNull(transportationAssessment);

            if (!geographicOpportunity.candidateAssessment()
                    .equals(

                            transportationAssessment
                                    .geographicCandidate()
                    )) {

                throw new IllegalArgumentException(

                        "Geographic and transportation "
                                + "candidate assessments must match"
                );
            }
        }
    }

    public record AssessmentPage(

            ShipmentGeographicDiscoveryResult discovery,

            ShipmentGeographicSequence.Pattern pattern,

            Instant initialArrivalAt,

            String scenarioBasisReference,

            TravelEstimationPolicySnapshot travelPolicy,

            HandlingProfileSnapshot organizationHandlingProfile,

            Map<UUID, HandlingProfileSnapshot>
            locationHandlingProfiles,

            Map<GeographicCompatibilityEvaluation.Status, Long>
            geographicStatusCounts,

            int limit,

            int offset,

            List<CandidateAssessment> candidates

    ) {

        public AssessmentPage {

            Objects.requireNonNull(discovery);

            Objects.requireNonNull(pattern);

            Objects.requireNonNull(initialArrivalAt);

            Objects.requireNonNull(scenarioBasisReference);

            Objects.requireNonNull(travelPolicy);

            Objects.requireNonNull(organizationHandlingProfile);

            locationHandlingProfiles =
                    Map.copyOf(locationHandlingProfiles);

            geographicStatusCounts =
                    Map.copyOf(geographicStatusCounts);

            candidates = List.copyOf(candidates);
        }

        public int totalCandidates() {

            return discovery.candidateCount();
        }
    }

    private final ShipmentGeographicDiscoveryService
            discoveryService;

    private final HandlingProfileRepository
            handlingRepository;

    private final TravelEstimationPolicyRepository
            travelRepository;

    public TransportationOpportunityAssessmentService(

            ShipmentGeographicDiscoveryService discoveryService,

            HandlingProfileRepository handlingRepository,

            TravelEstimationPolicyRepository travelRepository

    ) {

        this.discoveryService =
                Objects.requireNonNull(discoveryService);

        this.handlingRepository =
                Objects.requireNonNull(handlingRepository);

        this.travelRepository =
                Objects.requireNonNull(travelRepository);
    }

    // ========================================================
    // Read-only transportation opportunity assessment
    // ========================================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.READ_COMMITTED
    )
    public AssessmentPage assess(

            UUID organizationId,

            UUID referenceShipmentId,

            Instant windowStart,

            Instant windowEnd,

            Instant initialArrivalAt,

            ShipmentGeographicSequence.Pattern pattern,

            int limit,

            int offset

    ) {

        Objects.requireNonNull(organizationId);

        Objects.requireNonNull(referenceShipmentId);

        Objects.requireNonNull(windowStart);

        Objects.requireNonNull(windowEnd);

        Objects.requireNonNull(initialArrivalAt);

        Objects.requireNonNull(pattern);

        validatePagination(limit, offset);

        var discovery = discoveryService.discover(

                organizationId,

                referenceShipmentId,

                windowStart,

                windowEnd
        );

        if (

                !organizationId.equals(
                        discovery.referenceShipment()
                                .organizationId()
                )

                        || !referenceShipmentId.equals(
                        discovery.referenceShipment()
                                .shipmentId()
                )

        ) {

            throw new IllegalStateException(

                    "Discovery results do not match "
                            + "the requested shipment and organization"
            );
        }

        var opportunities =
                ShipmentGeographicOpportunity.prioritize(

                        discovery,

                        pattern
                );

        var geographicStatusCounts =
                new EnumMap<
                        GeographicCompatibilityEvaluation.Status,
                        Long>(
                        GeographicCompatibilityEvaluation.Status.class
                );

        for (var status :
                GeographicCompatibilityEvaluation.Status.values()) {

            geographicStatusCounts.put(
                    status,
                    0L
            );
        }

        for (var opportunity : opportunities) {

            geographicStatusCounts.merge(

                    opportunity.representativeEvaluation()
                            .status(),

                    1L,

                    Long::sum
            );
        }

        // Evaluate only the requested candidate page.

        var page = opportunities.stream()

                .skip(offset)

                .limit(limit)

                .toList();

        // Capture one organization travel policy for the page.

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

                    "Travel policy belongs to another organization"
            );
        }

        // Capture one organization handling profile.

        var organizationHandlingProfile =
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

                organizationHandlingProfile,

                organizationId,

                Optional.empty()
        );

        // Retrieve location overrides in one batch.

        Set<UUID> locationIds =
                collectLocationIds(page);

        Map<UUID, HandlingProfileSnapshot>
                locationHandlingProfiles =

                locationIds.isEmpty()

                        ? Map.of()

                        : handlingRepository.findLocationProfiles(

                        organizationId,

                        locationIds
                );

        Map<UUID, HandlingDurationProfile>
                locationEstimates = new HashMap<>();

        locationHandlingProfiles.forEach(

                (locationId, snapshot) -> {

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
                }
        );

        var organizationEstimates =
                organizationHandlingProfile
                        .toHandlingDurationProfile();

        var travelModel =
                Optional.of(travelPolicy.effectiveModel());

        // Reuse the existing combined assessment engine.

        List<CandidateAssessment> assessed =
                new ArrayList<>();

        for (var opportunity : page) {

            var candidate =
                    opportunity.candidateAssessment();

            var scenarioInputs =
                    PreliminaryTransportationScenario.inputsFor(

                            candidate,

                            initialArrivalAt
                    );

            var transportationAssessment =
                    ShipmentTransportationOpportunityAssessment.evaluate(

                            candidate,

                            organizationEstimates,

                            locationEstimates,

                            travelModel,

                            scenarioInputs
                    );

            assessed.add(

                    new CandidateAssessment(

                            opportunity,

                            transportationAssessment
                    )
            );
        }

        return new AssessmentPage(

                discovery,

                pattern,

                initialArrivalAt,

                PreliminaryTransportationScenario.BASIS_REFERENCE,

                travelPolicy,

                organizationHandlingProfile,

                locationHandlingProfiles,

                geographicStatusCounts,

                limit,

                offset,

                assessed
        );
    }

    // ========================================================
    // Pagination validation
    // ========================================================

    private static void validatePagination(

            int limit,

            int offset

    ) {

        if (limit < 1 || limit > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(

                    "Page size must be between 1 and "
                            + MAX_PAGE_SIZE
            );
        }

        if (offset < 0) {

            throw new IllegalArgumentException(

                    "Page offset cannot be negative"
            );
        }
    }

    // ========================================================
    // Location batching
    // ========================================================

    private static Set<UUID> collectLocationIds(

            List<ShipmentGeographicOpportunity> opportunities

    ) {

        Set<UUID> locations = new HashSet<>();

        for (var opportunity : opportunities) {

            var candidate =
                    opportunity.candidateAssessment();

            locations.add(

                    candidate.referenceShipment()
                            .origin()
                            .locationId()
            );

            locations.add(

                    candidate.referenceShipment()
                            .destination()
                            .locationId()
            );

            locations.add(

                    candidate.candidateShipment()
                            .origin()
                            .locationId()
            );

            locations.add(

                    candidate.candidateShipment()
                            .destination()
                            .locationId()
            );
        }

        return Set.copyOf(locations);
    }

    private static void validateHandlingScope(

            HandlingProfileSnapshot snapshot,

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        Objects.requireNonNull(snapshot);

        if (

                !organizationId.equals(

                        snapshot.configuration().organizationId()
                )

                        || !locationId.equals(

                        snapshot.configuration().locationId()
                )

        ) {

            throw new IllegalStateException(

                    "Handling profile does not match "
                            + "the requested organization or location"
            );
        }
    }
}