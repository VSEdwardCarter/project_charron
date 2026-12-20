package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.routing.domain.RoadRouteLeg;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingProvenance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class ValhallaRoutingResponseMapper {

    private ValhallaRoutingResponseMapper() {
    }

    public static RoadRoutingOutcome.Success map(

            Map<?, ?> response,

            RoadRoutingRequest request,

            RoutingProvenance provenance,

            Set<RoadRoutingOutcome.Limitation> limitations

    ) {

        Objects.requireNonNull(response);

        Objects.requireNonNull(request);

        Objects.requireNonNull(provenance);

        Objects.requireNonNull(limitations);

        var trip = requiredObject(response, "trip");

        int status = requiredNumber(
                trip,
                "status"
        ).intValueExact();

        if (status != 0) {

            throw new IllegalArgumentException(
                    "Valhalla did not report a successful trip"
            );
        }

        String units = requiredText(trip, "units");

        if (!"kilometers".equals(units)) {

            throw new IllegalArgumentException(
                    "Unexpected Valhalla distance units: "
                            + units
            );
        }

        validateWaypointSequence(trip, request);

        var summary = requiredObject(trip, "summary");

        long distanceMeters = distanceMeters(summary);

        Duration travelDuration = travelDuration(summary);

        var rawLegs = requiredArray(trip, "legs");

        if (rawLegs.size()
                != request.expectedLegCount()) {

            throw new IllegalArgumentException(
                    "Valhalla route leg count does not match "
                            + "the requested waypoint sequence"
            );
        }

        List<RoadRouteLeg> legs = new ArrayList<>();

        for (int index = 0; index < rawLegs.size(); index++) {

            if (!(rawLegs.get(index)
                    instanceof Map<?, ?> rawLeg)) {

                throw new IllegalArgumentException(
                        "Invalid Valhalla route leg"
                );
            }

            var legSummary = requiredObject(
                    rawLeg,
                    "summary"
            );

            var geometry = ValhallaPolylineDecoder.decode(
                    requiredText(rawLeg, "shape")
            );

            legs.add(
                    new RoadRouteLeg(

                            index,

                            distanceMeters(legSummary),

                            travelDuration(legSummary),

                            geometry
                    )
            );
        }

        return new RoadRoutingOutcome.Success(

                request,

                provenance,

                distanceMeters,

                travelDuration,

                legs,

                limitations
        );
    }

    private static void validateWaypointSequence(

            Map<?, ?> trip,

            RoadRoutingRequest request

    ) {

        var locations = requiredArray(trip, "locations");

        if (locations.size() != request.waypoints().size()) {

            throw new IllegalArgumentException(
                    "Valhalla location count does not "
                            + "match request"
            );
        }

        for (int index = 0; index < locations.size(); index++) {

            if (!(locations.get(index)
                    instanceof Map<?, ?> location)) {

                throw new IllegalArgumentException(
                        "Invalid Valhalla route location"
                );
            }

            int originalIndex = requiredNumber(
                    location,
                    "original_index"
            ).intValueExact();

            if (originalIndex != index) {

                throw new IllegalArgumentException(
                        "Valhalla waypoint sequence was altered"
                );
            }
        }
    }

    private static long distanceMeters(

            Map<?, ?> summary

    ) {

        BigDecimal kilometers = requiredNumber(
                summary,
                "length"
        );

        if (kilometers.signum() < 0) {

            throw new IllegalArgumentException(
                    "Valhalla distance cannot be negative"
            );
        }

        return kilometers
                .movePointRight(3)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    private static Duration travelDuration(

            Map<?, ?> summary

    ) {

        BigDecimal seconds = requiredNumber(
                summary,
                "time"
        );

        if (seconds.signum() < 0) {

            throw new IllegalArgumentException(
                    "Valhalla duration cannot be negative"
            );
        }

        long nanoseconds = seconds
                .movePointRight(9)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        return Duration.ofNanos(nanoseconds);
    }

    private static Map<?, ?> requiredObject(

            Map<?, ?> parent,

            String field

    ) {

        if (!(parent.get(field)
                instanceof Map<?, ?> result)) {

            throw new IllegalArgumentException(
                    "Missing or invalid Valhalla object: "
                            + field
            );
        }

        return result;
    }

    private static List<?> requiredArray(

            Map<?, ?> parent,

            String field

    ) {

        if (!(parent.get(field)
                instanceof List<?> result)) {

            throw new IllegalArgumentException(
                    "Missing or invalid Valhalla array: "
                            + field
            );
        }

        return result;
    }

    private static String requiredText(

            Map<?, ?> parent,

            String field

    ) {

        if (!(parent.get(field)
                instanceof String result)
                || result.isBlank()) {

            throw new IllegalArgumentException(
                    "Missing or invalid Valhalla text: "
                            + field
            );
        }

        return result;
    }

    private static BigDecimal requiredNumber(

            Map<?, ?> parent,

            String field

    ) {

        if (!(parent.get(field)
                instanceof Number number)) {

            throw new IllegalArgumentException(
                    "Missing or invalid Valhalla number: "
                            + field
            );
        }

        return new BigDecimal(number.toString());
    }
}