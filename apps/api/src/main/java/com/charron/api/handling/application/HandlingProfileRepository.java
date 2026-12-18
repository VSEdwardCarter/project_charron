package com.charron.api.handling.application;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface HandlingProfileRepository {

    Optional<HandlingProfileSnapshot> findByScope(

            UUID organizationId,

            Optional<UUID> locationId
    );

    Map<UUID, HandlingProfileSnapshot> findLocationProfiles(

            UUID organizationId,

            Set<UUID> locationIds
    );

    Optional<HandlingProfileSnapshot> save(

            UUID organizationId,

            HandlingProfileConfiguration configuration,

            long expectedProfileRevision
    );
}