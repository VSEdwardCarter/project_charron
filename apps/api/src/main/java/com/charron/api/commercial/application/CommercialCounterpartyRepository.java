package com.charron.api.commercial.application;

import com.charron.api.commercial.domain.CommercialCounterparty;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommercialCounterpartyRepository {

    int MAX_PAGE_SIZE = 100;

    void insert(

            UUID organizationId,

            CommercialCounterparty counterparty

    );

    Optional<CommercialCounterparty> findById(

            UUID organizationId,

            UUID counterpartyId

    );

    List<CommercialCounterparty> findPage(

            UUID organizationId,

            int limit,

            long offset

    );

    boolean update(

            UUID organizationId,

            Instant expectedUpdatedAt,

            CommercialCounterparty replacement

    );
}