package com.charron.api.commercial.infrastructure;

import com.charron.api.commercial.application.ShipmentCommercialAgreementRepository;
import com.charron.api.commercial.domain.*;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;

import java.time.Instant;
import java.time.LocalDate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.charron.api.commercial.infrastructure.CommercialJdbcSupport.*;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcShipmentCommercialAgreementRepository
        implements ShipmentCommercialAgreementRepository {

    private final JdbcTemplate jdbcTemplate;

    private final CommercialShipmentSnapshotCodec codec;

    public JdbcShipmentCommercialAgreementRepository(

            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate,

            CommercialShipmentSnapshotCodec codec

    ) {

        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JdbcTemplate is required"
        );

        this.codec = Objects.requireNonNull(
                codec,
                "Commercial shipment snapshot codec is required"
        );
    }

    // ========================================================
    // Aggregate insertion
    // ========================================================

    @Override
    public void insert(

            UUID organizationId,

            ShipmentCommercialAgreement agreement

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(agreement);

        if (!organizationId.equals(
                agreement.organizationId()
        )) {

            throw new IllegalArgumentException(
                    "Agreement organization does not match "
                            + "the persistence organization"
            );
        }

        insertHeader(
                organizationId,
                agreement
        );

        for (CommercialPartySnapshot party :
                agreement.parties()) {

            insertParty(
                    organizationId,
                    agreement.id(),
                    party
            );
        }

        for (CommercialCompensation component :
                agreement.compensation()) {

            insertCompensation(
                    organizationId,
                    agreement.id(),
                    component
            );
        }
    }

    private void insertHeader(

            UUID organizationId,

            ShipmentCommercialAgreement agreement

    ) {

        var snapshot = agreement.shipmentSnapshot();

        var shipment = snapshot.shipment();

        var terms = agreement.terms();

        var agreedTotal = terms.agreedTotal() == null
                ? null
                : terms.agreedTotal().amount();

        String snapshotJson = codec.encode(snapshot);

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.shipment_commercial_agreements (

                    id,
                    organization_id,
                    shipment_id,
                    agreement_revision,
                    shipment_demand_revision,
                    shipment_reference,
                    origin_location_id,
                    destination_location_id,
                    available_for_pickup_at,
                    delivery_window_start,
                    delivery_window_end,
                    shipment_demand_snapshot,
                    source_type,
                    commercial_status,
                    compensation_direction,
                    confirmation_reference,
                    purchase_order_reference,
                    confirmation_date,
                    currency_code,
                    agreed_total_amount,
                    payment_terms,
                    detention_terms,
                    layover_terms,
                    cancellation_terms,
                    commercial_notes,
                    recorded_by_user_id,
                    recorded_at
                )

                VALUES (

                    ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?,

                    CAST(? AS JSONB),

                    ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?
                )
                """,

                agreement.id(),

                organizationId,

                shipment.id(),

                agreement.agreementRevision(),

                shipment.demandRevision(),

                shipment.reference(),

                shipment.originLocationId(),

                shipment.destinationLocationId(),

                timestamp(
                        shipment.availableForPickupAt()
                ),

                timestamp(
                        shipment.deliveryWindowStart()
                ),

                timestamp(
                        shipment.deliveryWindowEnd()
                ),

                snapshotJson,

                terms.sourceType().name(),

                terms.status().name(),

                terms.compensationDirection().name(),

                terms.confirmationReference(),

                terms.purchaseOrderReference(),

                terms.confirmationDate(),

                terms.currencyCode(),

                agreedTotal,

                terms.paymentTerms(),

                terms.detentionTerms(),

                terms.layoverTerms(),

                terms.cancellationTerms(),

                terms.commercialNotes(),

                agreement.recordedByUserId(),

                timestamp(agreement.recordedAt())
        );

        requireSingleInsertion(
                inserted,
                "commercial agreement"
        );
    }

    private void insertParty(

            UUID organizationId,

            UUID agreementId,

            CommercialPartySnapshot party

    ) {

        var identity = party.identity();

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.shipment_commercial_parties (

                    id,
                    organization_id,
                    agreement_id,
                    counterparty_id,
                    party_role,
                    party_ordinal,
                    company_name,
                    country_code,
                    mc_number,
                    dot_number,
                    contact_name,
                    contact_email,
                    contact_phone,
                    billing_address
                )

                VALUES (
                    ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?
                )
                """,

                party.id(),

                organizationId,

                agreementId,

                party.counterpartyId(),

                party.role().name(),

                party.ordinal(),

                identity.companyName(),

                identity.countryCode(),

                identity.mcNumber(),

                identity.dotNumber(),

                identity.contactName(),

                identity.contactEmail(),

                identity.contactPhone(),

                identity.billingAddress()
        );

        requireSingleInsertion(
                inserted,
                "commercial party"
        );
    }

    private void insertCompensation(

            UUID organizationId,

            UUID agreementId,

            CommercialCompensation component

    ) {

        int inserted = jdbcTemplate.update("""
                INSERT INTO public.shipment_commercial_compensation (

                    id,
                    organization_id,
                    agreement_id,
                    component_ordinal,
                    component_type,
                    description,
                    currency_code,
                    amount
                )

                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,

                component.id(),

                organizationId,

                agreementId,

                component.ordinal(),

                component.componentType().name(),

                component.description(),

                component.money().currencyCode(),

                component.money().amount()
        );

        requireSingleInsertion(
                inserted,
                "commercial compensation"
        );
    }

    // ========================================================
    // Agreement retrieval
    // ========================================================

    @Override
    public Optional<ShipmentCommercialAgreement> findById(

            UUID organizationId,

            UUID agreementId

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(agreementId);

        List<AgreementHeader> headers =
                jdbcTemplate.query("""
                        SELECT *
                        FROM public.shipment_commercial_agreements
                        WHERE organization_id = ?
                          AND id = ?
                        """,

                        this::readHeader,

                        organizationId,

                        agreementId
                );

        return assemble(
                organizationId,
                headers
        ).stream().findFirst();
    }

    @Override
    public Optional<ShipmentCommercialAgreement> findLatest(

            UUID organizationId,

            UUID shipmentId

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(shipmentId);

        List<AgreementHeader> headers =
                jdbcTemplate.query("""
                        SELECT *
                        FROM public.shipment_commercial_agreements
                        WHERE organization_id = ?
                          AND shipment_id = ?
                        ORDER BY agreement_revision DESC
                        LIMIT 1
                        """,

                        this::readHeader,

                        organizationId,

                        shipmentId
                );

        return assemble(
                organizationId,
                headers
        ).stream().findFirst();
    }

    @Override
    public List<ShipmentCommercialAgreement> findHistory(

            UUID organizationId,

            UUID shipmentId,

            int limit,

            long offset

    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(shipmentId);

        validatePage(
                limit,
                offset,
                MAX_PAGE_SIZE
        );

        List<AgreementHeader> headers =
                jdbcTemplate.query("""
                        SELECT *
                        FROM public.shipment_commercial_agreements
                        WHERE organization_id = ?
                          AND shipment_id = ?
                        ORDER BY agreement_revision DESC
                        LIMIT ?
                        OFFSET ?
                        """,

                        this::readHeader,

                        organizationId,

                        shipmentId,

                        limit,

                        offset
                );

        return assemble(
                organizationId,
                headers
        );
    }

    // ========================================================
    // Agreement header reconstruction
    // ========================================================

    private AgreementHeader readHeader(

            ResultSet rs,

            int rowNumber

    ) throws SQLException {

        UUID organizationId = rs.getObject(
                "organization_id",
                UUID.class
        );

        CommercialShipmentSnapshot snapshot =
                codec.decode(
                        rs.getString(
                                "shipment_demand_snapshot"
                        )
                );

        verifySnapshot(
                rs,
                organizationId,
                snapshot
        );

        String currency = rs.getString(
                "currency_code"
        );

        var totalAmount = rs.getBigDecimal(
                "agreed_total_amount"
        );

        CommercialMoney agreedTotal =
                totalAmount == null

                        ? null

                        : new CommercialMoney(
                        currency,
                        totalAmount
                );

        var terms = new CommercialTerms(

                CommercialTerms.SourceType.valueOf(
                        rs.getString("source_type")
                ),

                CommercialTerms.Status.valueOf(
                        rs.getString("commercial_status")
                ),

                CommercialTerms.CompensationDirection.valueOf(
                        rs.getString("compensation_direction")
                ),

                rs.getString("confirmation_reference"),

                rs.getString("purchase_order_reference"),

                rs.getObject(
                        "confirmation_date",
                        LocalDate.class
                ),

                currency,

                agreedTotal,

                rs.getString("payment_terms"),

                rs.getString("detention_terms"),

                rs.getString("layover_terms"),

                rs.getString("cancellation_terms"),

                rs.getString("commercial_notes")
        );

        return new AgreementHeader(

                rs.getObject("id", UUID.class),

                organizationId,

                rs.getLong("agreement_revision"),

                snapshot,

                terms,

                rs.getObject(
                        "recorded_by_user_id",
                        UUID.class
                ),

                readInstant(rs, "recorded_at")
        );
    }

    // ========================================================
    // Verify indexed shipment facts against the stored snapshot
    // ========================================================

    private static void verifySnapshot(

            ResultSet rs,

            UUID organizationId,

            CommercialShipmentSnapshot snapshot

    ) throws SQLException {

        var shipment = snapshot.shipment();

        boolean consistent =

                organizationId.equals(
                        shipment.organizationId()
                )

                        && shipment.id().equals(
                        rs.getObject(
                                "shipment_id",
                                UUID.class
                        )
                )

                        && shipment.demandRevision()
                        == rs.getLong(
                        "shipment_demand_revision"
                )

                        && shipment.reference().equals(
                        rs.getString("shipment_reference")
                )

                        && shipment.originLocationId().equals(
                        rs.getObject(
                                "origin_location_id",
                                UUID.class
                        )
                )

                        && shipment.destinationLocationId().equals(
                        rs.getObject(
                                "destination_location_id",
                                UUID.class
                        )
                )

                        && shipment.availableForPickupAt().equals(
                        readInstant(
                                rs,
                                "available_for_pickup_at"
                        )
                )

                        && shipment.deliveryWindowStart().equals(
                        readInstant(
                                rs,
                                "delivery_window_start"
                        )
                )

                        && shipment.deliveryWindowEnd().equals(
                        readInstant(
                                rs,
                                "delivery_window_end"
                        )
                );

        if (!consistent) {

            throw new IllegalStateException(
                    "Stored shipment snapshot does not match "
                            + "the commercial agreement header"
            );
        }
    }

    // ========================================================
    // Aggregate reconstruction
    // ========================================================

    private List<ShipmentCommercialAgreement> assemble(

            UUID organizationId,

            List<AgreementHeader> headers

    ) {

        if (headers.isEmpty()) {

            return List.of();
        }

        String placeholders = String.join(
                ", ",
                Collections.nCopies(
                        headers.size(),
                        "?"
                )
        );

        Object[] arguments =
                new Object[headers.size() + 1];

        arguments[0] = organizationId;

        for (int index = 0;
             index < headers.size();
             index++) {

            arguments[index + 1] =
                    headers.get(index).id();
        }

        Map<UUID, List<CommercialPartySnapshot>> parties =
                loadParties(
                        placeholders,
                        arguments
                );

        Map<UUID, List<CommercialCompensation>> compensation =
                loadCompensation(
                        placeholders,
                        arguments
                );

        return headers.stream()
                .map(header ->
                        header.toAgreement(

                                parties.getOrDefault(
                                        header.id(),
                                        List.of()
                                ),

                                compensation.getOrDefault(
                                        header.id(),
                                        List.of()
                                )
                        )
                )
                .toList();
    }

    // ========================================================
    // Batch party reconstruction
    // ========================================================

    private Map<UUID, List<CommercialPartySnapshot>> loadParties(

            String placeholders,

            Object[] arguments

    ) {

        String sql = """
                SELECT
                    id,
                    agreement_id,
                    counterparty_id,
                    party_role,
                    party_ordinal,
                    company_name,
                    country_code,
                    mc_number,
                    dot_number,
                    contact_name,
                    contact_email,
                    contact_phone,
                    billing_address

                FROM public.shipment_commercial_parties

                WHERE organization_id = ?
                  AND agreement_id IN (%s)

                ORDER BY
                    agreement_id,
                    party_role,
                    party_ordinal
                """.formatted(placeholders);

        List<PartyRow> rows = jdbcTemplate.query(

                sql,

                (rs, rowNumber) -> new PartyRow(

                        rs.getObject(
                                "agreement_id",
                                UUID.class
                        ),

                        new CommercialPartySnapshot(

                                rs.getObject(
                                        "id",
                                        UUID.class
                                ),

                                CommercialPartyRole.valueOf(
                                        rs.getString("party_role")
                                ),

                                rs.getInt("party_ordinal"),

                                rs.getObject(
                                        "counterparty_id",
                                        UUID.class
                                ),

                                readIdentity(
                                        rs,
                                        "company_name"
                                )
                        )
                ),

                arguments
        );

        Map<UUID, List<CommercialPartySnapshot>> grouped =
                new HashMap<>();

        for (PartyRow row : rows) {

            grouped.computeIfAbsent(

                    row.agreementId(),

                    ignored -> new ArrayList<>()

            ).add(row.party());
        }

        return grouped;
    }

    // ========================================================
    // Batch compensation reconstruction
    // ========================================================

    private Map<UUID, List<CommercialCompensation>>
    loadCompensation(

            String placeholders,

            Object[] arguments

    ) {

        String sql = """
                SELECT
                    id,
                    agreement_id,
                    component_ordinal,
                    component_type,
                    description,
                    currency_code,
                    amount

                FROM public.shipment_commercial_compensation

                WHERE organization_id = ?
                  AND agreement_id IN (%s)

                ORDER BY
                    agreement_id,
                    component_ordinal
                """.formatted(placeholders);

        List<CompensationRow> rows = jdbcTemplate.query(

                sql,

                (rs, rowNumber) -> new CompensationRow(

                        rs.getObject(
                                "agreement_id",
                                UUID.class
                        ),

                        new CommercialCompensation(

                                rs.getObject(
                                        "id",
                                        UUID.class
                                ),

                                rs.getInt(
                                        "component_ordinal"
                                ),

                                CommercialCompensation.ComponentType
                                        .valueOf(
                                                rs.getString(
                                                        "component_type"
                                                )
                                        ),

                                rs.getString("description"),

                                new CommercialMoney(

                                        rs.getString(
                                                "currency_code"
                                        ),

                                        rs.getBigDecimal(
                                                "amount"
                                        )
                                )
                        )
                ),

                arguments
        );

        Map<UUID, List<CommercialCompensation>> grouped =
                new HashMap<>();

        for (CompensationRow row : rows) {

            grouped.computeIfAbsent(

                    row.agreementId(),

                    ignored -> new ArrayList<>()

            ).add(row.component());
        }

        return grouped;
    }

    // ========================================================
    // Internal reconstruction records
    // ========================================================

    private record AgreementHeader(

            UUID id,

            UUID organizationId,

            long revision,

            CommercialShipmentSnapshot snapshot,

            CommercialTerms terms,

            UUID recordedByUserId,

            Instant recordedAt

    ) {

        private ShipmentCommercialAgreement toAgreement(

                List<CommercialPartySnapshot> parties,

                List<CommercialCompensation> compensation

        ) {

            return new ShipmentCommercialAgreement(

                    id,

                    organizationId,

                    revision,

                    snapshot,

                    terms,

                    parties,

                    compensation,

                    recordedByUserId,

                    recordedAt
            );
        }
    }

    private record PartyRow(

            UUID agreementId,

            CommercialPartySnapshot party

    ) {
    }

    private record CompensationRow(

            UUID agreementId,

            CommercialCompensation component

    ) {
    }
}