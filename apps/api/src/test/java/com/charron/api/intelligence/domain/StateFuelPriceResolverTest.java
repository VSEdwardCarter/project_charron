package com.charron.api.intelligence.domain;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static com.charron.api.intelligence.domain
        .StateFuelPriceResolver.FuelProduct.*;

import static com.charron.api.intelligence.domain
        .StateFuelPriceResolver.ResolutionBasis.*;

import static com.charron.api.intelligence.domain
        .StateFuelPriceResolver.UnavailableReason.*;

import static org.junit.jupiter.api.Assertions.*;

class StateFuelPriceResolverTest {

    private static final Set<String> DIESEL_SOURCES =
            Set.of(
                    "NUS",
                    "R10", "R1X", "R1Y", "R1Z",
                    "R20", "R30", "R40",
                    "R50", "R5XCA", "SCA"
            );

    private static final Set<String> GASOLINE_SOURCES =
            Set.of(
                    "NUS",
                    "R10", "R1X", "R1Y", "R1Z",
                    "R20", "R30", "R40",
                    "R50", "R5XCA",
                    "SCA", "SCO", "SFL",
                    "SMA", "SMN", "SNY",
                    "SOH", "STX", "SWA",
                    "Y05LA", "Y05SF", "Y35NY",
                    "Y44HO", "Y48SE", "YBOS",
                    "YCLE", "YDEN", "YMIA", "YORD"
            );

    @Test
    void supportsAllStatesAndDistrictOfColumbia() {

        assertEquals(
                Set.of(
                        "AL", "AK", "AZ", "AR", "CA",
                        "CO", "CT", "DE", "FL", "GA",
                        "HI", "ID", "IL", "IN", "IA",
                        "KS", "KY", "LA", "ME", "MD",
                        "MA", "MI", "MN", "MS", "MO",
                        "MT", "NE", "NV", "NH", "NJ",
                        "NM", "NY", "NC", "ND", "OH",
                        "OK", "OR", "PA", "RI", "SC",
                        "SD", "TN", "TX", "UT", "VT",
                        "VA", "WA", "WV", "WI", "WY",
                        "DC"
                ),
                StateFuelPriceResolver.supportedStates()
        );
    }

    @Test
    void coloradoUsesRegionalDiesel() {

        var result = StateFuelPriceResolver.resolve(
                "CO",
                DIESEL,
                DIESEL_SOURCES
        );

        assertTrue(result.available());

        assertEquals(REGIONAL_ESTIMATE, result.basis());

        assertEquals("R40", result.sourceCode());
    }

    @Test
    void coloradoUsesDirectGasolineBeforeRegional() {

        var result = StateFuelPriceResolver.resolve(
                "CO",
                REGULAR_GASOLINE,
                GASOLINE_SOURCES
        );

        assertTrue(result.available());

        assertEquals(STATE_AVERAGE, result.basis());

        assertEquals("SCO", result.sourceCode());
    }

    @Test
    void californiaUsesDirectDiesel() {

        var result = StateFuelPriceResolver.resolve(
                "CA",
                DIESEL,
                DIESEL_SOURCES
        );

        assertEquals(STATE_AVERAGE, result.basis());

        assertEquals("SCA", result.sourceCode());
    }

    @Test
    void resolvesEachRegionalGrouping() {

        Map<String, String> expected =
                Map.of(
                        "ME", "R1X",
                        "PA", "R1Y",
                        "VA", "R1Z",
                        "KS", "R20",
                        "TX", "R30",
                        "CO", "R40",
                        "OR", "R5XCA",
                        "DC", "R1Y"
                );

        expected.forEach((state, source) -> {

            var result = StateFuelPriceResolver.resolve(
                    state,
                    DIESEL,
                    DIESEL_SOURCES
            );

            assertEquals(
                    source,
                    result.sourceCode(),
                    state
            );

            assertEquals(
                    REGIONAL_ESTIMATE,
                    result.basis(),
                    state
            );
        });
    }

    @Test
    void fallsBackWhenDirectObservationIsUnavailable() {

        var result = StateFuelPriceResolver.resolve(
                "CO",
                REGULAR_GASOLINE,
                Set.of("R40", "YDEN")
        );

        assertEquals(REGIONAL_ESTIMATE, result.basis());

        assertEquals("R40", result.sourceCode());
    }

    @Test
    void fallsBackToApplicableParentRegion() {

        var result = StateFuelPriceResolver.resolve(
                "NY",
                DIESEL,
                Set.of("R10")
        );

        assertEquals(REGIONAL_ESTIMATE, result.basis());

        assertEquals("R10", result.sourceCode());
    }

    @Test
    void californiaNeverUsesRegionExcludingCalifornia() {

        var result = StateFuelPriceResolver.resolve(
                "CA",
                DIESEL,
                Set.of("R5XCA")
        );

        assertFalse(result.available());

        assertEquals(UNAVAILABLE, result.basis());

        assertNull(result.sourceCode());
    }

    @Test
    void metropolitanPriceDoesNotRepresentEntireState() {

        var result = StateFuelPriceResolver.resolve(
                "CO",
                REGULAR_GASOLINE,
                Set.of("YDEN")
        );

        assertFalse(result.available());

        assertEquals(
                NO_AVAILABLE_REPORTING_SERIES,
                result.unavailableReason()
        );
    }

    @Test
    void nationalPriceIsNotSilentlyUsedAsStatePrice() {

        var result = StateFuelPriceResolver.resolve(
                "CO",
                DIESEL,
                Set.of("NUS")
        );

        assertEquals(UNAVAILABLE, result.basis());

        assertNull(result.sourceCode());
    }

    @Test
    void alaskaAndHawaiiAreExcludedFromDieselResolution() {

        for (String state : Set.of("AK", "HI")) {

            var result = StateFuelPriceResolver.resolve(
                    state,
                    DIESEL,
                    DIESEL_SOURCES
            );

            assertFalse(result.available());

            assertEquals(
                    OUTSIDE_SURVEY_COVERAGE,
                    result.unavailableReason()
            );
        }
    }

    @Test
    void alaskaAndHawaiiCanUseRegionalGasoline() {

        for (String state : Set.of("AK", "HI")) {

            var result = StateFuelPriceResolver.resolve(
                    state,
                    REGULAR_GASOLINE,
                    GASOLINE_SOURCES
            );

            assertTrue(result.available());

            assertEquals(REGIONAL_ESTIMATE, result.basis());

            assertEquals("R5XCA", result.sourceCode());
        }
    }

    @Test
    void verifiesCompleteDieselCoverageClassification() {

        long direct = 0;
        long regional = 0;
        long unavailable = 0;

        for (String state :
                StateFuelPriceResolver.supportedStates()) {

            var result = StateFuelPriceResolver.resolve(
                    state,
                    DIESEL,
                    DIESEL_SOURCES
            );

            switch (result.basis()) {

                case STATE_AVERAGE -> direct++;

                case REGIONAL_ESTIMATE -> regional++;

                case UNAVAILABLE -> unavailable++;
            }
        }

        assertEquals(1, direct);

        assertEquals(48, regional);

        assertEquals(2, unavailable);
    }

    @Test
    void verifiesCompleteGasolineCoverageClassification() {

        long direct = 0;
        long regional = 0;
        long unavailable = 0;

        for (String state :
                StateFuelPriceResolver.supportedStates()) {

            var result = StateFuelPriceResolver.resolve(
                    state,
                    REGULAR_GASOLINE,
                    GASOLINE_SOURCES
            );

            switch (result.basis()) {

                case STATE_AVERAGE -> direct++;

                case REGIONAL_ESTIMATE -> regional++;

                case UNAVAILABLE -> unavailable++;
            }
        }

        assertEquals(9, direct);

        assertEquals(42, regional);

        assertEquals(0, unavailable);
    }

    @Test
    void normalizesStateCodes() {

        var result = StateFuelPriceResolver.resolve(
                " co ",
                DIESEL,
                DIESEL_SOURCES
        );

        assertEquals("CO", result.stateCode());
    }

    @Test
    void rejectsUnsupportedStateCodes() {

        assertThrows(
                IllegalArgumentException.class,
                () -> StateFuelPriceResolver.resolve(
                        "XX",
                        DIESEL,
                        DIESEL_SOURCES
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> StateFuelPriceResolver.resolve(
                        null,
                        DIESEL,
                        DIESEL_SOURCES
                )
        );
    }

    @Test
    void handlesUnavailableReportingData() {

        var result = StateFuelPriceResolver.resolve(
                "CO",
                DIESEL,
                Set.of()
        );

        assertFalse(result.available());

        assertEquals(
                NO_AVAILABLE_REPORTING_SERIES,
                result.unavailableReason()
        );
    }
}