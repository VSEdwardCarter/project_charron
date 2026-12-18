package com.charron.api.common.measurement;

import java.time.Duration;
import java.util.Objects;

public record DurationRange(

        Duration minimum,

        Duration maximum

) {

    public DurationRange {

        Objects.requireNonNull(minimum);
        Objects.requireNonNull(maximum);

        if (minimum.isNegative() || maximum.isNegative()) {

            throw new IllegalArgumentException(
                    "Duration bounds cannot be negative"
            );
        }

        if (minimum.compareTo(maximum) > 0) {

            throw new IllegalArgumentException(
                    "Minimum duration cannot exceed maximum duration"
            );
        }
    }

    public static DurationRange exact(Duration duration) {

        return new DurationRange(
                duration,
                duration
        );
    }

    public static DurationRange zero() {

        return exact(Duration.ZERO);
    }

    public boolean isExact() {

        return minimum.equals(maximum);
    }

    public Duration width() {

        return maximum.minus(minimum);
    }

    public boolean contains(Duration duration) {

        Objects.requireNonNull(duration);

        return duration.compareTo(minimum) >= 0
                && duration.compareTo(maximum) <= 0;
    }

    public DurationRange plus(DurationRange other) {

        Objects.requireNonNull(other);

        return new DurationRange(
                minimum.plus(other.minimum()),
                maximum.plus(other.maximum())
        );
    }
}