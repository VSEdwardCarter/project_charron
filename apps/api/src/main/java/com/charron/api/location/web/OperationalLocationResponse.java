package com.charron.api.location.web;

import com.charron.api.location.domain.CoordinateSource;
import com.charron.api.location.domain.LocationType;
import com.charron.api.location.domain.OperationalLocation;

import java.time.Instant;
import java.util.UUID;

public record OperationalLocationResponse(
        UUID id,
        UUID geographicReferenceId,
        String name,
        LocationType locationType,
        String streetAddress,
        String streetAddressLine2,
        String city,
        String stateProvince,
        String postalCode,
        String countryCode,
        double latitude,
        double longitude,
        CoordinateSource coordinateSource,
        Instant createdAt,
        Instant updatedAt
) {

    public static OperationalLocationResponse from(
            OperationalLocation location
    ) {

        return new OperationalLocationResponse(
                location.id(),
                location.geographicReferenceId(),
                location.name(),
                location.locationType(),
                location.streetAddress(),
                location.streetAddressLine2(),
                location.city(),
                location.stateProvince(),
                location.postalCode(),
                location.countryCode(),
                location.coordinates().latitude(),
                location.coordinates().longitude(),
                location.coordinateSource(),
                location.createdAt(),
                location.updatedAt()
        );
    }
}