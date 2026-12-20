package com.charron.api.commercial.domain;

import java.time.LocalDate;
import java.util.Objects;

public record CommercialTerms(

        SourceType sourceType,

        Status status,

        CompensationDirection compensationDirection,

        String confirmationReference,

        String purchaseOrderReference,

        LocalDate confirmationDate,

        String currencyCode,

        CommercialMoney agreedTotal,

        String paymentTerms,

        String detentionTerms,

        String layoverTerms,

        String cancellationTerms,

        String commercialNotes

) {

    public CommercialTerms {

        Objects.requireNonNull(
                sourceType,
                "Commercial source type is required"
        );

        Objects.requireNonNull(
                status,
                "Commercial status is required"
        );

        Objects.requireNonNull(
                compensationDirection,
                "Compensation direction is required"
        );

        confirmationReference = CommercialText.optional(
                confirmationReference,
                "Confirmation reference",
                100
        );

        purchaseOrderReference = CommercialText.optional(
                purchaseOrderReference,
                "Purchase order reference",
                100
        );

        currencyCode = CommercialText.optional(
                currencyCode,
                "Currency code",
                3
        );

        if (currencyCode != null) {

            CommercialMoney.validateCurrency(currencyCode);
        }

        if (agreedTotal != null) {

            agreedTotal.requireNonNegative();

            if (currencyCode == null) {

                throw new IllegalArgumentException(
                        "An agreed total requires a currency"
                );
            }

            if (!currencyCode.equals(
                    agreedTotal.currencyCode()
            )) {

                throw new IllegalArgumentException(
                        "Agreed total currency must match "
                                + "the agreement currency"
                );
            }
        }

        if (status == Status.AGREED) {

            if (agreedTotal == null) {

                throw new IllegalArgumentException(
                        "An agreed commercial record requires "
                                + "an agreed total"
                );
            }

            if (compensationDirection
                    == CompensationDirection.UNDETERMINED) {

                throw new IllegalArgumentException(
                        "An agreed commercial record requires "
                                + "a determined compensation direction"
                );
            }
        }

        paymentTerms = CommercialText.optional(
                paymentTerms,
                "Payment terms",
                2000
        );

        detentionTerms = CommercialText.optional(
                detentionTerms,
                "Detention terms",
                2000
        );

        layoverTerms = CommercialText.optional(
                layoverTerms,
                "Layover terms",
                2000
        );

        cancellationTerms = CommercialText.optional(
                cancellationTerms,
                "Cancellation terms",
                2000
        );

        commercialNotes = CommercialText.optional(
                commercialNotes,
                "Commercial notes",
                4000
        );
    }

    public enum SourceType {

        RATE_CONFIRMATION,

        DIRECT_AGREEMENT,

        CONTRACT,

        MANUAL,

        OTHER

    }

    public enum Status {

        DRAFT,

        OFFERED,

        AGREED,

        VOIDED

    }

    public enum CompensationDirection {

        RECEIVABLE,

        PAYABLE,

        UNDETERMINED

    }
}