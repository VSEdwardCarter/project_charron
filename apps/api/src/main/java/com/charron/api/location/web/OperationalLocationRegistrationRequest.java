package com.charron.api.location.web;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.location.domain.LocationType;

public record OperationalLocationRegistrationRequest(
        String name,
        LocationType locationType,
        String streetAddress,
        String streetAddressLine2,
        String city,
        String stateProvince,
        String postalCode,
        String countryCode,
        Double latitude,
        Double longitude
) {

    public GeographicCoordinates toCoordinates() {

        if (locationType == null) {

            throw new IllegalArgumentException(
                    "Location type is required"
            );
        }

        if (latitude == null || longitude == null) {

            throw new IllegalArgumentException(
                    "Latitude and longitude are required"
            );
        }

        return new GeographicCoordinates(
                latitude,
                longitude
        );
    }
}