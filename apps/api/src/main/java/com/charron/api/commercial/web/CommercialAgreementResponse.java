package com.charron.api.commercial.web;

import com.charron.api.commercial.domain.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CommercialAgreementResponse(

        UUID id,

        UUID organizationId,

        UUID shipmentId,

        long agreementRevision,

        long shipmentDemandRevision,

        CommercialShipmentSnapshot shipmentSnapshot,

        TermsResponse terms,

        List<CommercialPartySnapshot> parties,

        List<CompensationResponse> compensation,

        UUID recordedByUserId,

        Instant recordedAt

) {

    public static CommercialAgreementResponse from(
            ShipmentCommercialAgreement agreement
    ) {

        return new CommercialAgreementResponse(

                agreement.id(),

                agreement.organizationId(),

                agreement.shipmentId(),

                agreement.agreementRevision(),

                agreement.shipmentDemandRevision(),

                agreement.shipmentSnapshot(),

                TermsResponse.from(
                        agreement.terms()
                ),

                agreement.parties(),

                agreement.compensation()
                        .stream()
                        .map(CompensationResponse::from)
                        .toList(),

                agreement.recordedByUserId(),

                agreement.recordedAt()
        );
    }

    public record TermsResponse(

            CommercialTerms.SourceType sourceType,

            CommercialTerms.Status status,

            CommercialTerms.CompensationDirection compensationDirection,

            String confirmationReference,

            String purchaseOrderReference,

            LocalDate confirmationDate,

            String currencyCode,

            String agreedTotalAmount,

            String paymentTerms,

            String detentionTerms,

            String layoverTerms,

            String cancellationTerms,

            String commercialNotes

    ) {

        static TermsResponse from(
                CommercialTerms terms
        ) {

            return new TermsResponse(

                    terms.sourceType(),

                    terms.status(),

                    terms.compensationDirection(),

                    terms.confirmationReference(),

                    terms.purchaseOrderReference(),

                    terms.confirmationDate(),

                    terms.currencyCode(),

                    terms.agreedTotal() == null
                            ? null
                            : terms.agreedTotal()
                            .amount()
                            .toPlainString(),

                    terms.paymentTerms(),

                    terms.detentionTerms(),

                    terms.layoverTerms(),

                    terms.cancellationTerms(),

                    terms.commercialNotes()
            );
        }
    }

    public record CompensationResponse(

            UUID id,

            int ordinal,

            CommercialCompensation.ComponentType componentType,

            String description,

            String currencyCode,

            String amount

    ) {

        static CompensationResponse from(
                CommercialCompensation component
        ) {

            return new CompensationResponse(

                    component.id(),

                    component.ordinal(),

                    component.componentType(),

                    component.description(),

                    component.money().currencyCode(),

                    component.money().amount().toPlainString()
            );
        }
    }
}