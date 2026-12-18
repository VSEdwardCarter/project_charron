package com.charron.api.shipment.application;

import com.charron.api.shipment.domain.ShipmentGeographicCandidateAssessment;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryPopulation;
import com.charron.api.shipment.domain.ShipmentGeographicDiscoveryResult;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

@Service
public class ShipmentGeographicDiscoveryService {

    public static final int MAX_CANDIDATES =
            ShipmentGeographicRepository.MAX_QUERY_ROWS - 1;

    private final ShipmentGeographicRepository repository;

    public ShipmentGeographicDiscoveryService(
            ShipmentGeographicRepository repository
    ) {

        this.repository = Objects.requireNonNull(
                repository,
                "Shipment geographic repository is required"
        );
    }

    @Transactional(
            readOnly = true,
            isolation = Isolation.READ_COMMITTED
    )
    public ShipmentGeographicDiscoveryResult discover(

            UUID organizationId,

            UUID referenceShipmentId,

            Instant windowStart,

            Instant windowEnd

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                referenceShipmentId,
                "Reference shipment ID is required"
        );

        Objects.requireNonNull(
                windowStart,
                "Discovery window start is required"
        );

        Objects.requireNonNull(
                windowEnd,
                "Discovery window end is required"
        );

        if (!windowStart.isBefore(windowEnd)) {

            throw new IllegalArgumentException(
                    "Discovery window start must precede window end"
            );
        }

        ShipmentGeographicDiscoveryPopulation population =
                repository.findDiscoveryPopulation(

                        organizationId,

                        referenceShipmentId,

                        windowStart,

                        windowEnd,

                        MAX_CANDIDATES + 1

                ).orElseThrow(() ->
                        new NoSuchElementException(
                                "Pending reference shipment not found"
                        )
                );

        if (!organizationId.equals(
                population.referenceShipment().organizationId()
        ) || !referenceShipmentId.equals(
                population.referenceShipment().shipmentId()
        )) {

            throw new IllegalStateException(
                    "Discovery population does not match "
                            + "the requested reference shipment"
            );
        }

        if (population.candidates().size() > MAX_CANDIDATES) {

            throw new ShipmentGeographicDiscoveryLimitException(
                    MAX_CANDIDATES
            );
        }

        List<ShipmentGeographicCandidateAssessment> assessments =
                population.candidates()
                        .stream()
                        .map(candidate ->
                                new ShipmentGeographicCandidateAssessment(

                                        population.referenceShipment(),

                                        candidate,

                                        population.policySnapshot()
                                )
                        )
                        .toList();

        return new ShipmentGeographicDiscoveryResult(

                population.referenceShipment(),

                population.policySnapshot(),

                windowStart,

                windowEnd,

                assessments
        );
    }
}