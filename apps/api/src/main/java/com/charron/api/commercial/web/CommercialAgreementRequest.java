package com.charron.api.commercial.web;

import com.charron.api.commercial.application.CommercialAgreementInput;
import com.charron.api.commercial.domain.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CommercialAgreementRequest(

        TermsRequest terms,

        List<CommercialAgreementInput.PartyInput> parties,

        List<CompensationRequest> compensation

) {

    public CommercialAgreementInput toInput() {

        if (terms == null) {

            throw new IllegalArgumentException(
                    "Commercial terms are required"
            );
        }

        if (parties == null || compensation == null) {

            throw new IllegalArgumentException(
                    "Party and compensation collections are required"
            );
        }

        if (parties.size() > CommercialAgreementInput.MAX_PARTIES
                || compensation.size()
                > CommercialAgreementInput.MAX_COMPENSATION_COMPONENTS) {

            throw new IllegalArgumentException(
                    "Commercial agreement exceeds "
                            + "the supported collection limits"
            );
        }

        if (parties.stream().anyMatch(
                java.util.Objects::isNull
        ) || compensation.stream().anyMatch(
                java.util.Objects::isNull
        )) {

            throw new IllegalArgumentException(
                    "Commercial collections cannot contain null entries"
            );
        }

        return new CommercialAgreementInput(

                terms.toDomain(),

                parties,

                compensation.stream()
                        .map(CompensationRequest::toInput)
                        .toList()
        );
    }

    public record TermsRequest(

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

        CommercialTerms toDomain() {

            if (sourceType == null
                    || status == null
                    || compensationDirection == null) {

                throw new IllegalArgumentException(
                        "Source type, commercial status "
                                + "and compensation direction are required"
                );
            }

            CommercialMoney total = agreedTotalAmount == null

                    ? null

                    : money(
                    currencyCode,
                    agreedTotalAmount
            );

            return new CommercialTerms(

                    sourceType,

                    status,

                    compensationDirection,

                    confirmationReference,

                    purchaseOrderReference,

                    confirmationDate,

                    currencyCode,

                    total,

                    paymentTerms,

                    detentionTerms,

                    layoverTerms,

                    cancellationTerms,

                    commercialNotes
            );
        }
    }

    public record CompensationRequest(

            CommercialCompensation.ComponentType componentType,

            String description,

            String currencyCode,

            String amount

    ) {

        CommercialAgreementInput.CompensationInput toInput() {

            if (componentType == null) {

                throw new IllegalArgumentException(
                        "Compensation component type is required"
                );
            }

            return new CommercialAgreementInput.CompensationInput(

                    componentType,

                    description,

                    money(currencyCode, amount)
            );
        }
    }

    private static CommercialMoney money(

            String currencyCode,

            String amount

    ) {

        if (currencyCode == null) {

            throw new IllegalArgumentException(
                    "Compensation currency is required"
            );
        }

        if (amount == null
                || amount.length() > 21
                || !amount.matches(
                "-?[0-9]{1,15}(\\.[0-9]{1,4})?"
        )) {

            throw new IllegalArgumentException(
                    "Compensation amount must contain "
                            + "a valid decimal value with "
                            + "up to four fractional digits"
            );
        }

        return new CommercialMoney(

                currencyCode,

                new BigDecimal(amount)
        );
    }
}