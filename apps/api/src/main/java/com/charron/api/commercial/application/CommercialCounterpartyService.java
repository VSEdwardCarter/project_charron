package com.charron.api.commercial.application;

import com.charron.api.commercial.domain.CommercialCounterparty;
import com.charron.api.commercial.domain.CommercialPartyIdentity;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.TenantContextHolder;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class CommercialCounterpartyService {

    private final CommercialCounterpartyRepository repository;

    public CommercialCounterpartyService(
            CommercialCounterpartyRepository repository
    ) {

        this.repository = Objects.requireNonNull(
                repository,
                "Commercial counterparty repository is required"
        );
    }

    // ========================================================
    // Counterparty registration
    // ========================================================

    @Transactional
    public CommercialCounterparty create(

            UUID organizationId,

            String reference,

            CommercialPartyIdentity identity,

            String taxIdentifier

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        Instant now = Instant.now().truncatedTo(
                ChronoUnit.MICROS
        );

        var counterparty = new CommercialCounterparty(

                UUID.randomUUID(),

                organizationId,

                reference,

                identity,

                taxIdentifier,

                now,

                now
        );

        repository.insert(
                organizationId,
                counterparty
        );

        return repository.findById(

                organizationId,

                counterparty.id()

        ).orElseThrow(() ->
                new IllegalStateException(
                        "Persisted commercial counterparty "
                                + "could not be retrieved"
                )
        );
    }

    // ========================================================
    // Counterparty modification
    // ========================================================

    @Transactional
    public CommercialCounterparty modify(

            UUID organizationId,

            UUID counterpartyId,

            Instant expectedUpdatedAt,

            String reference,

            CommercialPartyIdentity identity,

            String taxIdentifier

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.MANAGE_COMMERCIAL_DATA
        );

        Objects.requireNonNull(counterpartyId);

        Objects.requireNonNull(expectedUpdatedAt);

        var current = repository.findById(

                organizationId,

                counterpartyId

        ).orElseThrow(() ->
                new NoSuchElementException(
                        "Commercial counterparty not found"
                )
        );

        if (!current.updatedAt().equals(
                expectedUpdatedAt
        )) {

            throw new OptimisticLockingFailureException(
                    "Commercial counterparty has changed"
            );
        }

        Instant updatedAt = Instant.now().truncatedTo(
                ChronoUnit.MICROS
        );

        if (!updatedAt.isAfter(current.updatedAt())) {

            updatedAt = current.updatedAt().plus(
                    1,
                    ChronoUnit.MICROS
            );
        }

        var replacement = new CommercialCounterparty(

                current.id(),

                current.organizationId(),

                reference,

                identity,

                taxIdentifier,

                current.createdAt(),

                updatedAt
        );

        if (sameIdentity(current, replacement)) {

            return current;
        }

        boolean updated = repository.update(

                organizationId,

                expectedUpdatedAt,

                replacement
        );

        if (!updated) {

            throw new OptimisticLockingFailureException(
                    "Commercial counterparty update "
                            + "could not be applied"
            );
        }

        return repository.findById(

                organizationId,

                counterpartyId

        ).orElseThrow(() ->
                new IllegalStateException(
                        "Updated counterparty could not be retrieved"
                )
        );
    }

    private static boolean sameIdentity(

            CommercialCounterparty current,

            CommercialCounterparty replacement

    ) {

        return Objects.equals(
                current.reference(),
                replacement.reference()
        )

                && current.identity().equals(
                replacement.identity()
        )

                && Objects.equals(
                current.taxIdentifier(),
                replacement.taxIdentifier()
        );
    }

    // ========================================================
    // Counterparty retrieval
    // ========================================================

    @Transactional(readOnly = true)
    public Optional<CommercialCounterparty> findById(

            UUID organizationId,

            UUID counterpartyId

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return repository.findById(

                organizationId,

                counterpartyId
        );
    }

    @Transactional(readOnly = true)
    public List<CommercialCounterparty> findPage(

            UUID organizationId,

            int limit,

            long offset

    ) {

        requirePermission(

                organizationId,

                OrganizationPermission.READ_COMMERCIAL_DATA
        );

        return repository.findPage(

                organizationId,

                limit,

                offset
        );
    }

    // ========================================================
    // Application authorization
    // ========================================================

    private static void requirePermission(

            UUID organizationId,

            OrganizationPermission permission

    ) {

        Objects.requireNonNull(organizationId);

        var context = TenantContextHolder.requireContext();

        if (!organizationId.equals(
                context.organizationId()
        )) {

            throw new AccessDeniedException(
                    "Commercial organization access denied"
            );
        }

        if (!context.hasPermission(permission)) {

            throw new AccessDeniedException(
                    "Commercial operation is not permitted"
            );
        }
    }
}