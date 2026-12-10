package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Semaphore;

@Component
public final class NativeAuthenticationRateLimiter {

    private static final Duration WINDOW =
            Duration.ofMinutes(15);

    private static final int ACCOUNT_ATTEMPTS = 5;

    private static final int SOURCE_ATTEMPTS = 30;

    private static final int MAX_TRACKED_IDENTIFIERS = 10_000;

    private static final int MAX_CONCURRENT_VERIFICATIONS = 8;

    private final UserRepository userRepository;

    private final Cache<String, Bucket> accountBuckets =
            Caffeine.newBuilder()
                    .maximumSize(MAX_TRACKED_IDENTIFIERS)
                    .expireAfterAccess(WINDOW.multipliedBy(2))
                    .build();

    private final Cache<String, Bucket> sourceBuckets =
            Caffeine.newBuilder()
                    .maximumSize(MAX_TRACKED_IDENTIFIERS)
                    .expireAfterAccess(WINDOW.multipliedBy(2))
                    .build();

    private final Semaphore verificationSlots =
            new Semaphore(MAX_CONCURRENT_VERIFICATIONS);

    public NativeAuthenticationRateLimiter(
            UserRepository userRepository
    ) {

        this.userRepository = Objects.requireNonNull(
                userRepository,
                "User repository is required"
        );
    }

    public boolean tryAcquire(
            String accountIdentifier,
            String sourceIdentifier
    ) {

        if (!verificationSlots.tryAcquire()) {
            return false;
        }

        boolean admitted = false;

        try {

            // Apply source limits before database access.

            String sourceKey = normalizeSource(
                    sourceIdentifier
            );

            Bucket sourceBucket = sourceBuckets.get(
                    sourceKey,
                    key -> createBucket(SOURCE_ATTEMPTS)
            );

            if (!sourceBucket.tryConsume(1)) {
                return false;
            }

            // Resolve known identifiers to a stable user UUID.

            String accountKey = resolveAccountKey(
                    accountIdentifier
            );

            Bucket accountBucket = accountBuckets.get(
                    accountKey,
                    key -> createBucket(ACCOUNT_ATTEMPTS)
            );

            admitted = accountBucket.tryConsume(1);

            return admitted;

        } finally {

            if (!admitted) {
                verificationSlots.release();
            }
        }
    }

    public void release() {

        verificationSlots.release();
    }

    private String resolveAccountKey(String identifier) {

        if (identifier == null
                || identifier.isBlank()
                || identifier.length() > 254) {

            return "invalid-account";
        }

        String normalized = identifier.strip()
                .toLowerCase(Locale.ROOT);

        Optional<User> user =
                normalized.contains("@")
                        ? userRepository.findByEmail(normalized)
                        : userRepository.findByUsername(normalized);

        return user
                .map(value -> "user:" + value.id())
                .orElseGet(() -> "unknown:" + normalized);
    }

    private Bucket createBucket(int capacity) {

        return Bucket.builder()
                .addLimit(limit -> limit
                        .capacity(capacity)
                        .refillIntervally(capacity, WINDOW)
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