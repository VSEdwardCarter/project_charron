package com.charron.api.common.measurement;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class DurationRangeTest {

    @Test
    void createsExactDuration() {

        var range = DurationRange.exact(minutes(30));

        assertTrue(range.isExact());

        assertEquals(minutes(30), range.minimum());
        assertEquals(minutes(30), range.maximum());
        assertEquals(Duration.ZERO, range.width());
    }

    @Test
    void createsZeroDuration() {

        var range = DurationRange.zero();

        assertTrue(range.isExact());

        assertEquals(Duration.ZERO, range.minimum());
        assertEquals(Duration.ZERO, range.maximum());
    }

    @Test
    void calculatesRangeWidth() {

        var range = new DurationRange(
                minutes(20),
                minutes(60)
        );

        assertFalse(range.isExact());

        assertEquals(minutes(40), range.width());
    }

    @Test
    void containsInclusiveBounds() {

        var range = new DurationRange(
                minutes(20),
                minutes(60)
        );

        assertTrue(range.contains(minutes(20)));
        assertTrue(range.contains(minutes(40)));
        assertTrue(range.contains(minutes(60)));

        assertFalse(range.contains(minutes(19)));
        assertFalse(range.contains(minutes(61)));
    }

    @Test
    void addsIndependentDurationBounds() {

        var loading = new DurationRange(
                minutes(20),
                minutes(60)
        );

        var processing = new DurationRange(
                minutes(10),
                minutes(30)
        );

        var total = loading.plus(processing);

        assertEquals(minutes(30), total.minimum());
        assertEquals(minutes(90), total.maximum());
    }

    @Test
    void exactDurationCanBeAddedToRange() {

        var range = new DurationRange(
                minutes(20),
                minutes(60)
        );

        var total = range.plus(
                DurationRange.exact(minutes(30))
        );

        assertEquals(minutes(50), total.minimum());
        assertEquals(minutes(90), total.maximum());
    }

    @Test
    void rejectsNegativeBounds() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DurationRange(
                        minutes(-1),
                        minutes(30)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> DurationRange.exact(minutes(-1))
        );
    }

    @Test
    void rejectsReversedBounds() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DurationRange(
                        minutes(60),
                        minutes(20)
                )
        );
    }

    @Test
    void rejectsNullBounds() {

        assertThrows(
                NullPointerException.class,
                () -> new DurationRange(
                        null,
                        minutes(30)
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new DurationRange(
                        minutes(30),
                        null
                )
        );
    }

    private static Duration minutes(long value) {

        return Duration.ofMinutes(value);
    }
}