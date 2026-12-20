package com.charron.api.routing.infrastructure.valhalla;

import com.charron.api.location.domain.GeographicCoordinates;
import com.charron.api.routing.domain.RoadRouteGeometry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class ValhallaPolylineDecoder {

    private static final double PRECISION = 1_000_000.0;

    private static final int MAX_COMPONENT_GROUPS = 6;

    private ValhallaPolylineDecoder() {
    }

    public static RoadRouteGeometry decode(

            String encodedPolyline

    ) {

        Objects.requireNonNull(
                encodedPolyline,
                "Encoded polyline is required"
        );

        if (encodedPolyline.isEmpty()) {

            throw new IllegalArgumentException(
                    "Encoded polyline cannot be empty"
            );
        }

        List<GeographicCoordinates> coordinates =
                new ArrayList<>();

        int index = 0;

        long latitude = 0;

        long longitude = 0;

        while (index < encodedPolyline.length()) {

            var latitudeComponent = decodeComponent(
                    encodedPolyline,
                    index
            );

            index = latitudeComponent.nextIndex();

            var longitudeComponent = decodeComponent(
                    encodedPolyline,
                    index
            );

            index = longitudeComponent.nextIndex();

            latitude = Math.addExact(
                    latitude,
                    latitudeComponent.delta()
            );

            longitude = Math.addExact(
                    longitude,
                    longitudeComponent.delta()
            );

            coordinates.add(
                    new GeographicCoordinates(
                            latitude / PRECISION,
                            longitude / PRECISION
                    )
            );
        }

        return new RoadRouteGeometry(coordinates);
    }

    private static DecodedComponent decodeComponent(

            String encodedPolyline,

            int startIndex

    ) {

        int index = startIndex;

        long result = 0;

        for (int group = 0;
             group < MAX_COMPONENT_GROUPS;
             group++) {

            if (index >= encodedPolyline.length()) {

                throw new IllegalArgumentException(
                        "Truncated encoded polyline component"
                );
            }

            char character = encodedPolyline.charAt(index++);

            if (character < 63 || character > 126) {

                throw new IllegalArgumentException(
                        "Invalid encoded polyline character"
                );
            }

            int value = character - 63;

            result |= ((long) (value & 0x1f))
                    << (group * 5);

            if ((value & 0x20) == 0) {

                long delta = (result & 1L) == 0

                        ? result >>> 1

                        : -(result >>> 1) - 1;

                return new DecodedComponent(
                        delta,
                        index
                );
            }
        }

        throw new IllegalArgumentException(
                "Encoded polyline component exceeds "
                        + "supported geographic range"
        );
    }

    private record DecodedComponent(

            long delta,

            int nextIndex

    ) {
    }
}