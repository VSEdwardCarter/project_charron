package com.charron.api.intelligence.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class StateFuelPriceResolver {

    public static final String REFERENCE_VERSION = "1.0.0";

    public static final String REFERENCE_SOURCE =
            "U.S. Energy Information Administration";

    public static final String REFERENCE_URI =
            "https://www.eia.gov/petroleum/weekly/includes/padds.php";

    private static final Map<String, ReportingRegion>
            STATE_REGIONS = buildStateRegions();

    private StateFuelPriceResolver() {
    }

    public enum FuelProduct {

        DIESEL("diesel"),

        REGULAR_GASOLINE("regular_gasoline");

        private final String sourceValue;

        FuelProduct(String sourceValue) {

            this.sourceValue = sourceValue;
        }

        public String sourceValue() {

            return sourceValue;
        }
    }

    public enum ResolutionBasis {

        STATE_AVERAGE,

        REGIONAL_ESTIMATE,

        UNAVAILABLE
    }

    public enum UnavailableReason {

        OUTSIDE_SURVEY_COVERAGE,

        NO_AVAILABLE_REPORTING_SERIES
    }

    private enum ReportingRegion {

        NEW_ENGLAND(
                List.of("R1X", "R10"),
                Set.of(
                        "CT", "ME", "MA",
                        "NH", "RI", "VT"
                )
        ),

        CENTRAL_ATLANTIC(
                List.of("R1Y", "R10"),
                Set.of(
                        "DE", "DC", "MD",
                        "NJ", "NY", "PA"
                )
        ),

        LOWER_ATLANTIC(
                List.of("R1Z", "R10"),
                Set.of(
                        "FL", "GA", "NC",
                        "SC", "VA", "WV"
                )
        ),

        MIDWEST(
                List.of("R20"),
                Set.of(
                        "IL", "IN", "IA", "KS",
                        "KY", "MI", "MN", "MO",
                        "NE", "ND", "OH", "OK",
                        "SD", "TN", "WI"
                )
        ),

        GULF_COAST(
                List.of("R30"),
                Set.of(
                        "AL", "AR", "LA",
                        "MS", "NM", "TX"
                )
        ),

        ROCKY_MOUNTAIN(
                List.of("R40"),
                Set.of(
                        "CO", "ID", "MT",
                        "UT", "WY"
                )
        ),

        CALIFORNIA(
                List.of("R50"),
                Set.of("CA")
        ),

        WEST_COAST_EXCLUDING_CALIFORNIA(
                List.of("R5XCA", "R50"),
                Set.of(
                        "AK", "AZ", "HI",
                        "NV", "OR", "WA"
                )
        );

        private final List<String> sourceCodes;

        private final Set<String> states;

        ReportingRegion(
                List<String> sourceCodes,
                Set<String> states
        ) {

            this.sourceCodes =
                    List.copyOf(sourceCodes);

            this.states =
                    Set.copyOf(states);
        }
    }

    private static Map<String, ReportingRegion>
    buildStateRegions() {

        Map<String, ReportingRegion> regions =
                new HashMap<>();

        for (ReportingRegion region :
                ReportingRegion.values()) {

            for (String state : region.states) {

                ReportingRegion previous =
                        regions.putIfAbsent(
                                state,
                                region
                        );

                if (previous != null) {

                    throw new IllegalStateException(
                            "Duplicate state mapping: " + state
                    );
                }
            }
        }

        if (regions.size() != 51) {

            throw new IllegalStateException(
                    "Expected all 50 states and "
                            + "the District of Columbia"
            );
        }

        return Map.copyOf(regions);
    }

    public static Set<String> supportedStates() {

        return STATE_REGIONS.keySet();
    }

    /**
     * Available source codes must represent the requested
     * fuel product, reporting frequency, observation date
     * or forecast horizon, and contain a usable price.
     */
    public static Resolution resolve(
            String stateCode,
            FuelProduct fuelProduct,
            Set<String> availableSourceCodes
    ) {

        Objects.requireNonNull(fuelProduct);

        Objects.requireNonNull(availableSourceCodes);

        String state = normalizeState(stateCode);

        ReportingRegion region =
                STATE_REGIONS.get(state);

        // EIA weekly on-highway diesel survey coverage
        // excludes Alaska and Hawaii.

        if (fuelProduct == FuelProduct.DIESEL
                && Set.of("AK", "HI").contains(state)) {

            return new Resolution(
                    state,
                    fuelProduct,
                    ResolutionBasis.UNAVAILABLE,
                    null,
                    UnavailableReason.OUTSIDE_SURVEY_COVERAGE
            );
        }

        String directSourceCode = "S" + state;

        if (availableSourceCodes.contains(
                directSourceCode
        )) {

            return new Resolution(
                    state,
                    fuelProduct,
                    ResolutionBasis.STATE_AVERAGE,
                    directSourceCode,
                    null
            );
        }

        for (String regionCode : region.sourceCodes) {

            if (availableSourceCodes.contains(regionCode)) {

                return new Resolution(
                        state,
                        fuelProduct,
                        ResolutionBasis.REGIONAL_ESTIMATE,
                        regionCode,
                        null
                );
            }
        }

        return new Resolution(
                state,
                fuelProduct,
                ResolutionBasis.UNAVAILABLE,
                null,
                UnavailableReason.NO_AVAILABLE_REPORTING_SERIES
        );
    }

    private static String normalizeState(
            String stateCode
    ) {

        if (stateCode == null) {

            throw new IllegalArgumentException(
                    "State code is required"
            );
        }

        String normalized =
                stateCode.trim()
                        .toUpperCase(Locale.ROOT);

        if (!STATE_REGIONS.containsKey(normalized)) {

            throw new IllegalArgumentException(
                    "Unsupported US state code: " + normalized
            );
        }

        return normalized;
    }

    public record Resolution(

            String stateCode,

            FuelProduct fuelProduct,

            ResolutionBasis basis,

            String sourceCode,

            UnavailableReason unavailableReason

    ) {

        public boolean available() {

            return basis != ResolutionBasis.UNAVAILABLE;
        }
    }
}