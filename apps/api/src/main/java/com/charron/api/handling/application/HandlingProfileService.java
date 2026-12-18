package com.charron.api.handling.application;

import com.charron.api.handling.domain.HandlingProfileConfiguration;
import com.charron.api.handling.domain.HandlingProfileSnapshot;

import com.charron.api.location.application.OperationalLocationRepository;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class HandlingProfileService {

    private final HandlingProfileRepository profileRepository;

    private final OperationalLocationRepository locationRepository;

    public HandlingProfileService(

            HandlingProfileRepository profileRepository,

            OperationalLocationRepository locationRepository

    ) {

        this.profileRepository = Objects.requireNonNull(
                profileRepository
        );

        this.locationRepository = Objects.requireNonNull(
                locationRepository
        );
    }

    // ========================================================
    // Configured handling profile retrieval
    // ========================================================

    @Transactional(
            readOnly = true,
            isolation = Isolation.READ_COMMITTED
    )
    public HandlingProfileSnapshot get(

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                locationId,
                "Handling profile scope is required"
        );

        validateLocationScope(
                organizationId,
                locationId
        );

        return profileRepository.findByScope(

                organizationId,

                locationId

        ).orElseGet(() ->

                HandlingProfileSnapshot.unconfigured(

                        organizationId,

                        locationId
                )
        );
    }

    // ========================================================
    // Configured handling profile persistence
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public HandlingProfileSnapshot save(

            UUID organizationId,

            HandlingProfileConfiguration configuration,

            long expectedProfileRevision

    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Objects.requireNonNull(
                configuration,
                "Handling profile configuration is required"
        );

        if (!organizationId.equals(
                configuration.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Handling profile organization does not match "
                            + "the requested organization"
            );
        }

        if (expectedProfileRevision < 0L) {

            throw new IllegalArgumentException(
                    "Expected profile revision cannot be negative"
            );
        }

        validateLocationScope(

                organizationId,

                configuration.locationId()
        );

        return profileRepository.save(

                organizationId,

                configuration,

                expectedProfileRevision

        ).orElseThrow(() ->

                new OptimisticLockingFailureException(
                        "Handling duration profile has changed. "
                                + "Retrieve the current profile "
                                + "before saving."
                )
        );
    }

    // ========================================================
    // Operational location validation
    // ========================================================

    private void validateLocationScope(

            UUID organizationId,

            Optional<UUID> locationId

    ) {

        locationId.ifPresent(id -> {

            locationRepository.findById(

                    organizationId,

                    id

            ).orElseThrow(() ->

                    new NoSuchElementException(
                            "Operational location was not found"
                    )
            );
        });
    }
}