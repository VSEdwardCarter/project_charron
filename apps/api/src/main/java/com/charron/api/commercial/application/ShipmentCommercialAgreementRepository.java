package com.charron.api.commercial.application;

import com.charron.api.commercial.domain.ShipmentCommercialAgreement;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShipmentCommercialAgreementRepository {

    int MAX_PAGE_SIZE = 100;

    void insert(

            UUID organizationId,

            ShipmentCommercialAgreement agreement

    );

    Optional<ShipmentCommercialAgreement> findById(

            UUID organizationId,

            UUID agreementId

    );

    Optional<ShipmentCommercialAgreement> findLatest(

            UUID organizationId,

            UUID shipmentId

    );

    List<ShipmentCommercialAgreement> findHistory(

            UUID organizationId,

            UUID shipmentId,

            int limit,

            long offset

    );
}