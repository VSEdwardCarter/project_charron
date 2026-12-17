package com.charron.api.location.application;

import com.charron.api.location.domain.CoordinateSource;
import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.domain.OperationalLocation;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

@Service
public class OperationalLocationService {

    private final OperationalLocationRepository repository;

    public OperationalLocationService(
            OperationalLocationRepository repository
    ) {

        this.repository =
                Objects.requireNonNull(repository);
    }

    // ========================================================
    // Register an organization-owned operational location
    // ========================================================

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OperationalLocation register(
            UUID organizationId,
            String name,
            LocationType locationType,
            String streetAddress,
            String streetAddressLine2,
            String city,
            String stateProvince,
            String postalCode,
            String countryCode,
            GeographicCoordinates coordinates
    ) {

        Objects.requireNonNull(
                organizationId,
                "Organization ID is required"
        );

        Instant now = Instant.now();

        OperationalLocation location =
                new OperationalLocation(
                        UUID.randomUUID(),
                        organizationId,
                        null,
                        name,
                        locationType,
                        streetAddress,
                        streetAddressLine2,
                        city,
                        stateProvince,
                        postalCode,
                        countryCode,
                        coordinates,
                        CoordinateSource.USER_PROVIDED,
                        now,
                        now
                );

        repository.insert(
                organizationId,
                location
        );

        return repository.findById(
                organizationId,
                location.id()
        ).orElseThrow(
                () -> new IllegalStateException(
                        "Registered operational location "
                                + "could not be retrieved"
                )
        );
    }

    // ========================================================
    // Retrieve an individual operational location
    // ========================================================

    @Transactional(readOnly = true)
    public OperationalLocation findById(
            UUID organizationId,
            UUID locationId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(locationId);

        return repository.findById(
                organizationId,
                locationId
        ).orElseThrow(
                () -> new NoSuchElementException(
                        "Operational location not found: "
                                + locationId
                )
        );
    }

    // ========================================================
    // Retrieve a bounded page of operational locations
    // ========================================================

    @Transactional(readOnly = true)
    public List<OperationalLocation> findPage(
            UUID organizationId,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(organizationId);

        if (limit < 1
                || limit > OperationalLocationRepository.MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Page size must be between 1 and "
                            + OperationalLocationRepository.MAX_PAGE_SIZE
            );
        }

        if (offset < 0) {

            throw new IllegalArgumentException(
                    "Page offset must not be negative"
            );
        }

        return repository.findPage(
                organizationId,
                limit,
                offset
        );
    }
}