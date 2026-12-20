package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.routing.domain.RoadRoutingRequest;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

public final class ValhallaRoutingRequestMapper {

    private ValhallaRoutingRequestMapper() {
    }

    public static Map<String, Object> map(

            RoadRoutingRequest request

    ) {

        Objects.requireNonNull(request);

        var profile = request.vehicleProfile();

        if (!profile.hasCompleteCharacteristics()) {

            throw new IllegalArgumentException(
                    "Valhalla routing requires complete "
                            + "modeled truck characteristics"
            );
        }

        if (request.departureTime().isPresent()) {

            throw new IllegalArgumentException(
                    "Explicit departure time is not yet "
                            + "supported by the Valhalla adapter"
            );
        }

        var locations = request.waypoints()
                .stream()
                .map(coordinate -> Map.<String, Object>of(

                        "lat", coordinate.latitude(),

                        "lon", coordinate.longitude(),

                        "type", "break"
                ))
                .toList();

        Map<String, Object> truckOptions = Map.of(

                "weight",
                BigDecimal.valueOf(
                        profile.grossOperatingWeight().grams(),
                        6
                ),

                "length",
                BigDecimal.valueOf(
                        profile.overallLengthMillimeters(),
                        3
                ),

                "width",
                BigDecimal.valueOf(
                        profile.overallWidthMillimeters(),
                        3
                ),

                "height",
                BigDecimal.valueOf(
                        profile.overallHeightMillimeters(),
                        3
                ),

                "axle_count",
                profile.axleCount()
        );

        return Map.of(

                "locations", locations,

                "costing", "truck",

                "costing_options",
                Map.of("truck", truckOptions),

                "units", "kilometers",

                "format", "json"
        );
    }
}