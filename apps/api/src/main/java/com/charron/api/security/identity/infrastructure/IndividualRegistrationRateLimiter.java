package com.charron.api.security.identity.infrastructure;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Semaphore;

@Component
public final class IndividualRegistrationRateLimiter {

    private static final Duration WINDOW =
            Duration.ofHours(1);

    private static final int SOURCE_ATTEMPTS = 5;

    private static final int MAX_TRACKED_SOURCES = 10_000;

    private static final int MAX_CONCURRENT_REGISTRATIONS = 2;

    private final Cache<String, Bucket> sourceBuckets =
            Caffeine.newBuilder()
                    .maximumSize(MAX_TRACKED_SOURCES)
                    .expireAfterAccess(WINDOW.multipliedBy(2))
                    .build();

    private final Semaphore registrationSlots =
            new Semaphore(MAX_CONCURRENT_REGISTRATIONS);

    public boolean tryAcquire(String sourceIdentifier) {

        if (!registrationSlots.tryAcquire()) {
            return false;
        }

        boolean admitted = false;

        try {

            String sourceKey = normalizeSource(
                    sourceIdentifier
            );

            Bucket sourceBucket = sourceBuckets.get(
                    sourceKey,
                    key -> createBucket()
            );

            admitted = sourceBucket.tryConsume(1);

            return admitted;

        } finally {

            if (!admitted) {
                registrationSlots.release();
            }
        }
    }

    public void release() {

        registrationSlots.release();
    }

    private Bucket createBucket() {

        return Bucket.builder()
                .addLimit(limit -> limit
                        .capacity(SOURCE_ATTEMPTS)
                        .refillIntervally(
                                SOURCE_ATTEMPTS,
                                WINDOW
                        )
                )
                .build();
    }

    private String normalizeSource(String identifier) {

        if (identifier == null
                || identifier.isBlank()
                || identifier.length() > 128) {

            return "<unknown-source>";
        }

        return identifier.strip()
                .toLowerCase(Locale.ROOT);
    }
}