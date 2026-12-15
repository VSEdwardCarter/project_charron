package com.charron.api.operations.application;

import com.charron.api.operations.domain.DestinationDemand;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DestinationDemandRepository {

    List<DestinationDemand> findPendingDemand(
            UUID organizationId,
            Instant windowStart,
            Instant windowEnd
    );
}