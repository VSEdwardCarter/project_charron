package com.charron.api.location.application;

import com.charron.api.location.domain.OperationalLocation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OperationalLocationRepository {

    int MAX_PAGE_SIZE = 100;

    void insert(
            UUID organizationId,
            OperationalLocation location
    );

    Optional<OperationalLocation> findById(
            UUID organizationId,
            UUID locationId
    );

    List<OperationalLocation> findPage(
            UUID organizationId,
            int limit,
            long offset
    );
}