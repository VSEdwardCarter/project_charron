package com.charron.api.commercial.application;

import com.charron.api.cargo.application.CargoRepository;
import com.charron.api.commercial.domain.*;
import com.charron.api.location.application.OperationalLocationRepository;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.shipment.application.ShipmentRepository;
import com.charron.api.shipment.application.ShipmentService;
import com.charron.api.shipment.domain.Shipment;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class CommercialAgreementService {

    private final ShipmentCommercialAgreementRepository agreements;

    private final CommercialCounterpartyRepository counterparties;

    private final ShipmentRepository shipmentRepository;

    private final ShipmentService shipmentService;

    private final OperationalLocationRepository locations;

    private final CargoRepository cargoRepository;

    public CommercialAgreementService(

            ShipmentCommercialAgreementRepository agreements,

            CommercialCounterpartyRepository counterparties,

            ShipmentRepository shipmentRepository,

            ShipmentService shipmentService,

            OperationalLocationRepository locations,

            CargoRepository cargoRepository

    ) {

        this.agreements = Objects.requireNonNull(agreements);

        this.counterparties =
                Objects.requireNonNull(counterparties);

        this.shipmentRepository =
                Objects.requireNonNull(shipmentRepository);

        this.shipmentService =
                Objects.requireNonNull(shipmentService);

        this.locations = Objects.requireNonNull(locations);

        this.cargoRepository =
                Objects.requireNonNull(cargoRepository);
    }

    // ========================================================
    // Append commercial agreement revision
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentCommercialAgreement append(

            UUID organizationId,

            UUID shipmentId,

            long expectedDemandRevision,

            long expectedAgreementRevision,

            CommercialAgreementInput input

    ) {

        TenantContext context = requirePermission(

                organizationId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        return appendWithinTransaction(

                context,

                shipmentId,

                expectedDemandRevision,

                expectedAgreementRevision,

                input
        );
    }

    // ========================================================
    // Atomic shipment and commercial agreement creation
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentCommercialAgreement createShipmentWithAgreement(

            UUID organizationId,

            String reference,

            UUID originLocationId,

            UUID destinationLocationId,

            Instant availableForPickupAt,

            Instant deliveryWindowStart,

            Instant deliveryWindowEnd,

            List<ShipmentService.RequestedCargo> requestedCargo,

            CommercialAgreementInput input

    ) {

        TenantContext context = requirePermission(

                organizationId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        requirePermission(

                organizationId,

                OrganizationPermission.MANAGE_SHIPMENTS
        );

        Objects.requireNonNull(
                input,
                "Commercial agreement input is required"
        );

        Shipment shipment = shipmentService.create(

                organizationId,

                reference,

                originLocationId,

                destinationLocationId,

                availableForPickupAt,

                deliveryWindowStart,

                deliveryWindowEnd,

                requestedCargo
        );

        return appendWithinTransaction(

                context,

                shipment.id(),

                shipment.demandRevision(),

                0,

                input
        );
    }

    // ========================================================
    // Serialized revision creation
    // ========================================================

    private ShipmentCommercialAgreement appendWithinTransaction(

            TenantContext context,

            UUID shipmentId,

            long expectedDemandRevision,

            long expectedAgreementRevision,

            CommercialAgreementInput input

    ) {

        Objects.requireNonNull(
                shipmentId,
                "Shipment ID is required"
        );

        Objects.requireNonNull(
                input,
                "Commercial agreement input is required"
        );

        if (expectedDemandRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected shipment demand revision "
                            + "cannot be negative"
            );
        }

        if (expectedAgreementRevision < 0) {

            throw new IllegalArgumentException(
                    "Expected agreement revision "
                            + "cannot be negative"
            );
        }

        UUID organizationId =
                context.organizationId();

        // Reuse the existing shipment lock.
        // All agreement revisions for a shipment are
        // serialized through this boundary.

        Shipment shipment =
                shipmentRepository.findByIdForUpdate(

                        organizationId,

                        shipmentId

                ).orElseThrow(() ->
                        new NoSuchElementException(
                                "Shipment not found"
                        )
                );

        if (shipment.demandRevision()
                != expectedDemandRevision) {

            throw new OptimisticLockingFailureException(
                    "Shipment demand revision has changed. "
                            + "Expected: "
                            + expectedDemandRevision
                            + ", current: "
                            + shipment.demandRevision()
            );
        }

        long currentAgreementRevision =
                agreements.findLatest(

                        organizationId,

                        shipmentId

                ).map(
                        ShipmentCommercialAgreement::agreementRevision

                ).orElse(0L);

        if (currentAgreementRevision
                != expectedAgreementRevision) {

            throw new OptimisticLockingFailureException(
                    "Commercial agreement revision has changed. "
                            + "Expected: "
                            + expectedAgreementRevision
                            + ", current: "
                            + currentAgreementRevision
            );
        }

        long nextRevision = Math.addExact(
                currentAgreementRevision,
                1L
        );

        var snapshot = captureShipment(shipment);

        var parties = createParties(
                organizationId,
                input.parties()
        );

        var compensation = createCompensation(
                input.compensation()
        );

        var agreement = new ShipmentCommercialAgreement(

                UUID.randomUUID(),

                organizationId,

                nextRevision,

                snapshot,

                input.terms(),

                parties,

                compensation,

                context.userId(),

                Instant.now().truncatedTo(
                        ChronoUnit.MICROS
                )
        );

        agreements.insert(

                organizationId,

                agreement
        );

        return agreements.findById(

                organizationId,

                agreement.id()

        ).orElseThrow(() ->
                new IllegalStateException(
                        "Persisted commercial agreement "
                                + "could not be retrieved"
                )
        );
    }

    // ========================================================
    // Authoritative shipment snapshot
    // ========================================================

    private CommercialShipmentSnapshot captureShipment(
            Shipment shipment
    ) {

        UUID organizationId =
                shipment.organizationId();

        var origin = locations.findById(

                organizationId,

                shipment.originLocationId()

        ).orElseThrow(() ->
                new NoSuchElementException(
                        "Shipment origin location not found"
                )
        );

        var destination = locations.findById(

                organizationId,

                shipment.destinationLocationId()

        ).orElseThrow(() ->
                new NoSuchElementException(
                        "Shipment destination location not found"
                )
        );

        List<CommercialCargoSnapshot> cargo =
                new ArrayList<>();

        for (var line : shipment.cargo()) {

            var persistedCargo = cargoRepository.findById(

                    organizationId,

                    line.cargoId()

            ).orElseThrow(() ->
                    new NoSuchElementException(
                            "Shipment cargo not found"
                    )
            );

            cargo.add(
                    CommercialCargoSnapshot.capture(
                            line,
                            persistedCargo
                    )
            );
        }

        return CommercialShipmentSnapshot.capture(

                shipment,

                origin,

                destination,

                cargo
        );
    }

    // ========================================================
    // Commercial party creation
    // ========================================================

    private List<CommercialPartySnapshot> createParties(

            UUID organizationId,

            List<CommercialAgreementInput.PartyInput> inputs

    ) {

        Map<CommercialPartyRole, Integer> ordinals =
                new EnumMap<>(
                        CommercialPartyRole.class
                );

        List<CommercialPartySnapshot> parties =
                new ArrayList<>();

        for (var input : inputs) {

            if (input.counterpartyId() != null) {

                counterparties.findById(

                        organizationId,

                        input.counterpartyId()

                ).orElseThrow(() ->
                        new NoSuchElementException(
                                "Commercial counterparty not found"
                        )
                );
            }

            int ordinal = ordinals.merge(

                    input.role(),

                    1,

                    Integer::sum
            );

            parties.add(
                    new CommercialPartySnapshot(

                            UUID.randomUUID(),

                            input.role(),

                            ordinal,

                            input.counterpartyId(),

                            input.identity()
                    )
            );
        }

        return List.copyOf(parties);
    }

    // ========================================================
    // Compensation component creation
    // ========================================================

    private List<CommercialCompensation> createCompensation(

            List<CommercialAgreementInput.CompensationInput> inputs

    ) {

        List<CommercialCompensation> components =
                new ArrayList<>();

        int ordinal = 1;

        for (var input : inputs) {

            components.add(
                    new CommercialCompensation(

                            UUID.randomUUID(),

                            ordinal++,

                            input.componentType(),

                            input.description(),

                            input.money()
                    )
            );
        }

        return List.copyOf(components);
    }

    // ========================================================
    // Commercial agreement retrieval
    // ========================================================

    @Transactional(readOnly = true)
    public Optional<ShipmentCommercialAgreement> findById(

            UUID organizationId,

            UUID agreementId

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return agreements.findById(

                organizationId,

                agreementId
        );
    }

    @Transactional(readOnly = true)
    public Optional<ShipmentCommercialAgreement> findLatest(

            UUID organizationId,

            UUID shipmentId

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return agreements.findLatest(

                organizationId,

                shipmentId
        );
    }

    @Transactional(readOnly = true)
    public List<ShipmentCommercialAgreement> findHistory(

            UUID organizationId,

            UUID shipmentId,

            int limit,

            long offset

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return agreements.findHistory(

                organizationId,

                shipmentId,

                limit,

                offset
        );
    }

    // ========================================================
    // Application authorization boundary
    // ========================================================

    private static TenantContext requirePermission(

            UUID organizationId,

            OrganizationPermission permission

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        TenantContext context =
                TenantContextHolder.requireContext();

        if (!organizationId.equals(
                context.organizationId()
        )) {

            throw new AccessDeniedException(
                    "Commercial organization access denied"
            );
        }

        if (!context.hasPermission(permission)) {

            throw new AccessDeniedException(
                    "Commercial operation is not permitted"
            );
        }

        return context;
    }
}