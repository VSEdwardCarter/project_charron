package com.charron.api.handling.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class StopHandlingDurationEstimateTest {

    private Optional<Duration> minutes(long minutes) {

        return Optional.of(
                Duration.ofMinutes(minutes)
        );
    }

    @Test
    void calculatesCompleteHandlingDuration() {

        var estimate = new StopHandlingDurationEstimate(

                minutes(10),

                minutes(15),

                minutes(20),

                minutes(15)
        );

        assertTrue(
                estimate.isComplete()
        );

        assertEquals(

                Optional.of(Duration.ofMinutes(60)),

                estimate.totalServiceDuration()
        );

        assertTrue(
                estimate.missingActivities().isEmpty()
        );
    }

    @Test
    void distinguishesDifferentFacilityHandlingDurations() {

        var first = new StopHandlingDurationEstimate(

                minutes(10),

                minutes(15),

                minutes(20),

                minutes(15)
        );

        var second = new StopHandlingDurationEstimate(

                minutes(25),

                minutes(40),

                minutes(45),

                minutes(35)
        );

        Duration difference =
                second.totalServiceDuration().orElseThrow()

                        .minus(
                                first.totalServiceDuration()
                                        .orElseThrow()
                        );

        assertEquals(

                Duration.ofMinutes(85),

                difference
        );
    }

    @Test
    void retainsKnownDurationWhenEstimateIsIncomplete() {

        var estimate = new StopHandlingDurationEstimate(

                minutes(10),

                minutes(15),

                Optional.empty(),

                minutes(20)
        );

        assertFalse(
                estimate.isComplete()
        );

        assertTrue(
                estimate.totalServiceDuration().isEmpty()
        );

        assertEquals(

                Duration.ofMinutes(45),

                estimate.knownServiceDuration()
        );

        assertEquals(

                List.of(
                        StopHandlingDurationEstimate.Activity
                                .LOAD_RECONFIGURATION
                ),

                estimate.missingActivities()
        );
    }

    @Test
    void distinguishesZeroDurationFromUnknownDuration() {

        var estimate = new StopHandlingDurationEstimate(

                minutes(10),

                minutes(0),

                minutes(0),

                minutes(30)
        );

        assertTrue(
                estimate.isComplete()
        );

        assertEquals(

                Optional.of(Duration.ofMinutes(40)),

                estimate.totalServiceDuration()
        );
    }

    @Test
    void identifiesAllMissingActivities() {

        var estimate = new StopHandlingDurationEstimate(

                Optional.empty(),

                Optional.empty(),

                Optional.empty(),

                Optional.empty()
        );

        assertFalse(
                estimate.isComplete()
        );

        assertEquals(
                4,
                estimate.missingActivities().size()
        );

        assertEquals(

                Duration.ZERO,

                estimate.knownServiceDuration()
        );

        assertTrue(
                estimate.totalServiceDuration().isEmpty()
        );
    }

    @Test
    void rejectsNegativeActivityDurations() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new StopHandlingDurationEstimate(

                        minutes(10),

                        minutes(15),

                        minutes(-1),

                        minutes(20)
                )
        );
    }

    @Test
    void rejectsNullDurationOptional() {

        assertThrows(

                NullPointerException.class,

                () -> new StopHandlingDurationEstimate(

                        minutes(10),

                        minutes(15),

                        null,

                        minutes(20)
                )
        );
    }

    @Test
    void preservesImmutableMissingActivityResults() {

        var estimate = new StopHandlingDurationEstimate(

                minutes(10),

                Optional.empty(),

                minutes(15),

                minutes(20)
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> estimate.missingActivities().clear()
        );
    }
}