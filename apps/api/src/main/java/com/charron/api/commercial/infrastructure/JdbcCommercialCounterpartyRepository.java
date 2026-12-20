package com.charron.api.commercial.infrastructure;

import com.charron.api.commercial.application.CommercialCounterpartyRepository;
import com.charron.api.commercial.domain.CommercialCounterparty;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.charron.api.commercial.infrastructure.CommercialJdbcSupport.*;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcCommercialCounterpartyRepository
        implements CommercialCounterpartyRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcCommercialCounterpartyRepository(

            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate

    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );
    }

    @Override
    public void insert(

            UUID organizationId,

            CommercialCounterparty counterparty

    ) {

        requireOwnership(
                organizationId,
                counterparty
        );

        var identity = counterparty.identity();

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.commercial_counterparties (

                    id,
                    organization_id,
                    name,
                    reference,
                    country_code,
                    mc_number,
                    dot_number,
                    tax_identifier,
                    contact_name,
                    contact_email,
                    contact_phone,
                    billing_address,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?
                )
                """,

                counterparty.id(),

                organizationId,

                identity.companyName(),

                counterparty.reference(),

                identity.countryCode(),

                identity.mcNumber(),

                identity.dotNumber(),

                counterparty.taxIdentifier(),

                identity.contactName(),

                identity.contactEmail(),

                identity.contactPhone(),

                identity.billingAddress(),

                timestamp(counterparty.createdAt()),

                timestamp(counterparty.updatedAt())
        );

        requireSingleInsertion(
                inserted,
                "commercial counterparty"
        );
    }

    @Override
    public Optional<CommercialCounterparty> findById(

            UUID organizationId,

            UUID counterpartyId

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(counterpartyId);

        return jdbcTemplate.query("""
                SELECT
                    id,
                    organization_id,
                    name,
                    reference,
                    country_code,
                    mc_number,
                    dot_number,
                    tax_identifier,
                    contact_name,
                    contact_email,
                    contact_phone,
                    billing_address,
                    created_at,
                    updated_at
                FROM public.commercial_counterparties
                WHERE organization_id = ?
                  AND id = ?
                """,

                JdbcCommercialCounterpartyRepository::readCounterparty,

                organizationId,

                counterpartyId

        ).stream().findFirst();
    }

    @Override
    public List<CommercialCounterparty> findPage(

            UUID organizationId,

            int limit,

            long offset

    ) {

        Objects.requireNonNull(organizationId);

        validatePage(
                limit,
                offset,
                MAX_PAGE_SIZE
        );

        return jdbcTemplate.query("""
                SELECT
                    id,
                    organization_id,
                    name,
                    reference,
                    country_code,
                    mc_number,
                    dot_number,
                    tax_identifier,
                    contact_name,
                    contact_email,
                    contact_phone,
                    billing_address,
                    created_at,
                    updated_at
                FROM public.commercial_counterparties
                WHERE organization_id = ?
                ORDER BY lower(name), id
                LIMIT ?
                OFFSET ?
                """,

                JdbcCommercialCounterpartyRepository::readCounterparty,

                organizationId,

                limit,

                offset
        );
    }

    @Override
    public boolean update(

            UUID organizationId,

            Instant expectedUpdatedAt,

            CommercialCounterparty replacement

    ) {

        requireOwnership(
                organizationId,
                replacement
        );

        Objects.requireNonNull(expectedUpdatedAt);

        if (!replacement.updatedAt().equals(
                replacement.updatedAt().truncatedTo(
                        ChronoUnit.MICROS
                )
        )) {

            throw new IllegalArgumentException(
                    "Replacement timestamp must use "
                            + "microsecond precision"
            );
        }

        if (!replacement.updatedAt().isAfter(
                expectedUpdatedAt
        )) {

            throw new IllegalArgumentException(
                    "Replacement timestamp must advance "
                            + "the counterparty update timestamp"
            );
        }

        var identity = replacement.identity();

        int updated = jdbcTemplate.update("""
                UPDATE public.commercial_counterparties

                SET name = ?,
                    reference = ?,
                    country_code = ?,
                    mc_number = ?,
                    dot_number = ?,
                    tax_identifier = ?,
                    contact_name = ?,
                    contact_email = ?,
                    contact_phone = ?,
                    billing_address = ?,
                    updated_at = ?

                WHERE organization_id = ?
                  AND id = ?
                  AND created_at = ?
                  AND updated_at = ?
                """,

                identity.companyName(),

                replacement.reference(),

                identity.countryCode(),

                identity.mcNumber(),

                identity.dotNumber(),

                replacement.taxIdentifier(),

                identity.contactName(),

                identity.contactEmail(),

                identity.contactPhone(),

                identity.billingAddress(),

                timestamp(replacement.updatedAt()),

                organizationId,

                replacement.id(),

                timestamp(replacement.createdAt()),

                timestamp(expectedUpdatedAt)
        );

        return updated == 1;
    }

    private static CommercialCounterparty readCounterparty(

            ResultSet rs,

            int rowNumber

    ) throws SQLException {

        return new CommercialCounterparty(

                rs.getObject("id", UUID.class),

                rs.getObject("organization_id", UUID.class),

                rs.getString("reference"),

                readIdentity(rs, "name"),

                rs.getString("tax_identifier"),

                readInstant(rs, "created_at"),

                readInstant(rs, "updated_at")
        );
    }

    private static void requireOwnership(

            UUID organizationId,

            CommercialCounterparty counterparty

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(counterparty);

        if (!organizationId.equals(
                counterparty.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Counterparty organization does not "
                            + "match the persistence organization"
            );
        }
    }
}